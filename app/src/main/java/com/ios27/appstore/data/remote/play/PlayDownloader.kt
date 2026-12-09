package com.ios27.appstore.data.remote.play

import android.content.Context
import android.util.Log
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.PlayException
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.AppFile
import com.aurora.gplayapi.model.Delivery
import com.aurora.gplayapi.model.ItemFields
import com.aurora.gplayapi.session.AuthenticatedSession
import com.aurora.gplayapi.session.PlaySessions
import com.ios27.appstore.data.remote.NetworkModule
import com.ios27.appstore.data.repos.PurchasedVersionHistoryStore
import com.ios27.appstore.data.settings.DownloadSpeedLimiter
import com.ios27.appstore.installer.root.DownloadPausedException
import com.ios27.appstore.installer.root.Downloader
import com.ios27.appstore.installer.root.HttpStatusException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Resolves a Google Play delivery and downloads every installable file concurrently.
 *
 * This is the download half of the Play install pipeline. It deliberately knows nothing
 * about `PackageInstaller` or root: it produces concrete APK `File`s that the existing
 * [com.ios27.appstore.installer.root.RootPackageInstaller] commits in a single session.
 *
 * Responsibilities:
 *  - Resolve `client.delivery.resolveDelivery(...)` through [PlayAuthManager.withRetry],
 *    so a 401/429 transparently re-mints the anonymous session.
 *  - Map gplayapi's `AppFile`s into the transport-agnostic [FileData] DTOs, keeping the
 *    base APK first and every device-matched split (`config.arm64_v8a`, `config.xxhdpi`,
 *    `config.en`, …). OBB/patch expansion files are also mapped (with
 *    [FileData.obbType] 0/1) so their exact URL/version/size/sha1 reach the install
 *    layer, but they are never downloaded as APKs nor handed to a PackageInstaller
 *    session — `com.ios27.appstore.installer.root.ObbInstaller` places them at the
 *    standard `Android/obb/<pkg>/` path before the native install confirmation.
 *  - Download all APKs **concurrently** with OkHttp and publish one aggregate byte
 *    progress (sum of downloaded bytes / sum of content lengths) suitable for the iOS
 *    circular progress ring.
 *  - Verify SHA-256 (or SHA-1) checksums when Play supplied them and cache files under
 *    `cacheDir/play_downloads` with deterministic names. A cached file is reused only
 *    when its size and checksum both still match.
 *
 * Cancellation is cooperative: [cancelled] is polled in each read loop and the coroutine
 * context is checked as well, so [kotlinx.coroutines.CancellationException] propagates
 * to the caller. Every failure removes any partial/verification-failed file.
 */
/** Thrown when official Play metadata reports a paid app that the signed-in account does not own. */
class PaidAppNotOwnedException(
    val packageName: String,
    val price: String
) : IOException("Paid app ($price) is not owned by this Google account")

/** Thrown when Google Play rejects or cannot deliver a requested historical versionCode. */
class PlayHistoricalVersionUnavailableException(
    val packageName: String,
    val targetVersionCode: Long,
    reason: String
) : IOException(reason)

object PlayDownloader {
    /** Result of a full resolve + concurrent download cycle. */
    data class DownloadResult(
        /** All mapped descriptors: base APK, splits, then OBB entries (isObb == true). */
        val files: List<FileData>,
        /** Concrete local APK files in base-first order; feed straight into RootPackageInstaller. OBBs are excluded. */
        val localFiles: List<File>
    )

    /**
     * Thread-safe aggregation of per-file byte counts into a single 0..1 fraction.
     *
     * Extracted as a pure (Android/OkHttp-free) type so its arithmetic can be verified
     * by a plain JVM test. Each download reports its own *cumulative* byte count via
     * [update]; overwriting the slot rather than adding a delta makes progress robust
     * to duplicate/reordered callbacks from concurrent downloads.
     */
    class AggregateProgress(totals: List<Long>) {
        private val slotTotals = AtomicLongArray(totals.size).apply {
            for (i in totals.indices) set(i, totals[i].coerceAtLeast(0L))
        }
        private val downloaded = AtomicLongArray(totals.size)

        val totalBytes: Long
            get() {
                var sum = 0L
                var i = 0
                while (i < slotTotals.length()) {
                    sum += slotTotals.get(i)
                    i++
                }
                return sum
            }

        /** Fills in an unknown (`<= 0`) slot total from HTTP `Content-Length`. */
        fun updateFileTotal(index: Int, contentLength: Long) {
            if (contentLength > 0L && index in 0 until slotTotals.length()) {
                slotTotals.compareAndSet(index, 0L, contentLength)
            }
        }

        fun update(index: Int, bytesRead: Long): Snapshot {
            if (index in 0 until downloaded.length()) {
                downloaded.set(index, bytesRead.coerceAtLeast(0L))
            }
            return snapshot()
        }

        fun snapshot(): Snapshot {
            var sum = 0L
            var i = 0
            while (i < downloaded.length()) {
                sum += downloaded.get(i)
                i++
            }
            val total = totalBytes
            val fraction = if (total > 0L) {
                (sum.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            return Snapshot(sum, total, fraction)
        }

        data class Snapshot(val downloaded: Long, val total: Long, val fraction: Float)
    }

    private const val BUFFER_SIZE = 64 * 1024
    private const val CACHE_DIR = "play_downloads"
    private const val USER_AGENT = "iOS27AppStore/1.0 (Android)"
    private const val DELIVERY_TAG = "PlayDelivery"

    private val client: OkHttpClient get() = NetworkModule.downloadOkHttpClient
    private val playHttpEngine by lazy { OkHttpPlayHttpClient(NetworkModule.baseOkHttpClient) }

    private fun logD(tag: String, message: String) {
        runCatching { Log.d(tag, message) }
    }

    private fun logW(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
        }
    }

    /**
     * Resolves the current delivery for [packageName] and maps it to installable files.
     *
     * @param versionCode `0` lets Play serve the currently published version; pass the
     *   exact code from `AppInfo.versionCode` when updating a specific version.
     */
    suspend fun resolve(
        context: Context,
        packageName: String,
        versionCode: Long = 0L,
        offerType: Int = PlaySource.OFFER_TYPE_NORMAL
    ): List<FileData> {
        val manager = PlayClientProvider.get(context)
        val delivery = manager.withRetry { playClient ->
            playClient.delivery.resolveDelivery(
                packageName = packageName,
                versionCode = versionCode,
                offerType = offerType
            )
        }
        return mapDeliveryFiles(delivery, versionCode)
    }

    /**
     * Primary official Google Play purchase + delivery pipeline when signed in, with
     * automatic 401/403 `aasToken` session renewal and seamless anonymous/mirror fallback:
     *
     * 1. When [GooglePlayAuthManager] has an active session, calls
     *    [GooglePlayAuthManager.refreshSessionIfNeeded] to ensure valid credentials.
     * 2. Fetches official metadata (`versionCode`, `offerType`, `isFree`) via
     *    `PlayClient.apps.details(packageName, ...)`.
     * 3. Executes `PlayClient.delivery.resolveDelivery(packageName, versionCode, offerType)`
     *    under the [AuthenticatedSession] — running `/fdfe/acquire` + `/fdfe/purchase` +
     *    `/fdfe/delivery` to register the official Play license on the user's Google account
     *    and retrieve base APK, split APK, and OBB download URLs.
     * 4. On HTTP 401/403 token expiration, force-refreshes via `aasToken` once and retries.
     * 5. When signed out (or if authenticated delivery fails for device/region reasons),
     *    falls back to the shared anonymous `PlayClientProvider` path.
     */
    /**
     * Resolves a specific historical [targetVersionCode] strictly through the authenticated
     * Google Play `purchase` + `delivery` pipeline, never falling back to anonymous sessions
     * or third-party mirrors.
     */
    suspend fun resolveHistoricalPurchasedVersion(
        context: Context,
        packageName: String,
        targetVersionCode: Long,
        offerType: Int = PlaySource.OFFER_TYPE_NORMAL
    ): List<FileData> {
        if (targetVersionCode <= 0L) {
            throw PlayHistoricalVersionUnavailableException(
                packageName = packageName,
                targetVersionCode = targetVersionCode,
                reason = "Invalid target versionCode"
            )
        }
        return resolveWithDetails(
            context = context,
            packageName = packageName,
            offerType = offerType,
            targetVersionCode = targetVersionCode
        )
    }

    /**
     * Attempts to resolve a historical [targetVersionCode] for a free app via Google Play DFE
     * (using the active authenticated session when signed in, or Anonymous Play session otherwise).
     * Returns `null` cleanly if Play rejects or no longer serves that versionCode so the caller
     * can seamlessly fall back to the host mirror.
     */
    suspend fun resolveFreeHistoricalVersion(
        context: Context,
        packageName: String,
        targetVersionCode: Long,
        offerType: Int = PlaySource.OFFER_TYPE_NORMAL
    ): List<FileData>? {
        if (targetVersionCode <= 0L || packageName.isBlank()) return null
        val appContext = context.applicationContext
        val signedInSession = GooglePlayAuthManager.refreshSessionIfNeeded(
            context = appContext,
            force = false
        ).getOrNull() ?: GooglePlayAuthManager.currentAuthenticatedSession(appContext)

        if (signedInSession != null) {
            val authFiles = try {
                resolveAuthenticatedWithRetry(
                    context = appContext,
                    initialSession = signedInSession,
                    packageName = packageName,
                    defaultOfferType = offerType,
                    targetVersionCode = targetVersionCode
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            if (!authFiles.isNullOrEmpty() && authFiles.any { !it.isObb && it.url.isNotBlank() }) {
                return authFiles
            }
        }

        return try {
            val manager = PlayClientProvider.get(appContext)
            val delivery = manager.withRetry { playClient ->
                playClient.delivery.resolveDelivery(
                    packageName = packageName,
                    versionCode = targetVersionCode,
                    offerType = offerType
                )
            }
            val files = mapDeliveryFiles(delivery, targetVersionCode)
            val apkFiles = files.filter { !it.isObb && it.url.isNotBlank() }
            if (apkFiles.isEmpty()) return null
            if (delivery.versionCode > 0L && delivery.versionCode != targetVersionCode) return null
            if (apkFiles.any { it.versionCode > 0L && it.versionCode != targetVersionCode }) return null
            files
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun resolveWithDetails(
        context: Context,
        packageName: String,
        offerType: Int = PlaySource.OFFER_TYPE_NORMAL,
        targetVersionCode: Long? = null
    ): List<FileData> {
        val appContext = context.applicationContext
        val signedInSession = GooglePlayAuthManager.refreshSessionIfNeeded(
            context = appContext,
            force = false
        ).getOrNull() ?: GooglePlayAuthManager.currentAuthenticatedSession(appContext)

        if (targetVersionCode != null && targetVersionCode > 0L) {
            val session = signedInSession ?: throw PlayHistoricalVersionUnavailableException(
                packageName = packageName,
                targetVersionCode = targetVersionCode,
                reason = "Google Play account sign-in required for historical version re-download"
            )
            return resolveAuthenticatedWithRetry(
                context = appContext,
                initialSession = session,
                packageName = packageName,
                defaultOfferType = offerType,
                targetVersionCode = targetVersionCode
            )
        }

        if (signedInSession != null) {
            logD(
                DELIVERY_TAG,
                "Auth OK pkg=$packageName email=${signedInSession.email} gsfId=${signedInSession.gsfId}"
            )
            try {
                return resolveAuthenticatedWithRetry(
                    context = appContext,
                    initialSession = signedInSession,
                    packageName = packageName,
                    defaultOfferType = offerType,
                    targetVersionCode = null
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: PaidAppNotOwnedException) {
                throw e
            } catch (t: Throwable) {
                logW(
                    DELIVERY_TAG,
                    "Authenticated Play delivery failed for pkg=$packageName (${t.message}); falling back",
                    t
                )
            }
        }

        val manager = PlayClientProvider.get(appContext)
        var realVersionCode = 0L
        var effectiveOffer = offerType
        runCatching {
            manager.withRetry { client ->
                val app = client.apps.details(
                    packageName,
                    ItemFields.of(
                        AppField.VERSION,
                        AppField.SIZE,
                        AppField.PRICE,
                        AppField.RESTRICTION
                    )
                )
                realVersionCode = app.versionCode
                if (app.offerType > 0) effectiveOffer = app.offerType
                app
            }
        }.onFailure { t ->
            logW(
                "ApkDownload",
                "details($packageName) failed: ${t.message}; using vc=0"
            )
        }
        logD(
            "ApkDownload",
            "details->delivery pkg=$packageName vc=$realVersionCode ot=$effectiveOffer"
        )
        return resolve(appContext, packageName, realVersionCode, effectiveOffer)
    }

    private suspend fun resolveAuthenticatedWithRetry(
        context: Context,
        initialSession: AuthenticatedSession,
        packageName: String,
        defaultOfferType: Int,
        targetVersionCode: Long? = null
    ): List<FileData> {
        return try {
            executeAuthenticatedPurchaseAndDelivery(
                context = context,
                session = initialSession,
                packageName = packageName,
                defaultOfferType = defaultOfferType,
                targetVersionCode = targetVersionCode
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayException) {
            val statusCode = when (e) {
                is PlayException.Unauthorized -> e.code
                is PlayException.AppNotPurchased -> if (e.code == 403) 403 else null
                else -> null
            }
            if (statusCode == null) {
                if (targetVersionCode != null && targetVersionCode > 0L) {
                    throw PlayHistoricalVersionUnavailableException(
                        packageName = packageName,
                        targetVersionCode = targetVersionCode,
                        reason = e.message ?: "Google Play rejected versionCode=$targetVersionCode"
                    )
                }
                throw e
            }

            logW(
                DELIVERY_TAG,
                "HTTP $statusCode on pkg=$packageName — force-refreshing authToken via aasToken and retrying once"
            )
            val refreshed = GooglePlayAuthManager.refreshSessionIfNeeded(
                context = context,
                force = true
            ).getOrNull() ?: if (targetVersionCode != null && targetVersionCode > 0L) {
                throw PlayHistoricalVersionUnavailableException(
                    packageName = packageName,
                    targetVersionCode = targetVersionCode,
                    reason = e.message ?: "Google Play rejected versionCode=$targetVersionCode"
                )
            } else {
                throw e
            }

            logD(
                DELIVERY_TAG,
                "Auth refresh OK pkg=$packageName email=${refreshed.email} gsfId=${refreshed.gsfId}"
            )
            try {
                executeAuthenticatedPurchaseAndDelivery(
                    context = context,
                    session = refreshed,
                    packageName = packageName,
                    defaultOfferType = defaultOfferType,
                    targetVersionCode = targetVersionCode
                )
            } catch (retryEx: CancellationException) {
                throw retryEx
            } catch (retryEx: PlayHistoricalVersionUnavailableException) {
                throw retryEx
            } catch (retryEx: Throwable) {
                if (targetVersionCode != null && targetVersionCode > 0L) {
                    throw PlayHistoricalVersionUnavailableException(
                        packageName = packageName,
                        targetVersionCode = targetVersionCode,
                        reason = retryEx.message ?: "Google Play rejected versionCode=$targetVersionCode"
                    )
                }
                throw retryEx
            }
        }
    }

    private suspend fun executeAuthenticatedPurchaseAndDelivery(
        context: Context,
        session: AuthenticatedSession,
        packageName: String,
        defaultOfferType: Int,
        targetVersionCode: Long? = null
    ): List<FileData> {
        val playClient = PlayClient(
            engine = playHttpEngine,
            sessions = PlaySessions { session }
        )
        val details = try {
            playClient.apps.details(
                packageName = packageName,
                fields = ItemFields.of(
                    AppField.VERSION,
                    AppField.SIZE,
                    AppField.PRICE,
                    AppField.RESTRICTION
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (targetVersionCode != null && targetVersionCode > 0L) null else throw t
        }
        val versionCode = targetVersionCode?.takeIf { it > 0L } ?: (details?.versionCode ?: 0L)
        val offerType = if (details != null && details.offerType > 0) details.offerType else defaultOfferType
        if (versionCode <= 0L) {
            throw PlayException.NotFound(reason = "Play returned versionCode=0 for $packageName")
        }

        // Executes AuthenticatedDeliveryApi: /fdfe/acquire + /fdfe/purchase(vc) + /fdfe/delivery(vc, dtok)
        val delivery = try {
            playClient.delivery.resolveDelivery(
                packageName = packageName,
                versionCode = versionCode,
                offerType = offerType
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: PlayException.AppNotPurchased) {
            if (targetVersionCode != null && targetVersionCode > 0L) {
                if (e.code == 403) throw e
                throw PlayHistoricalVersionUnavailableException(
                    packageName = packageName,
                    targetVersionCode = targetVersionCode,
                    reason = e.message ?: "Google Play rejected historical versionCode=$targetVersionCode"
                )
            }
            val isTrulyPaid = details != null &&
                !details.isFree &&
                details.price.isNotBlank() &&
                !details.price.equals("Free", ignoreCase = true) &&
                details.price != "0"
            if (isTrulyPaid && e.code != 403) {
                throw PaidAppNotOwnedException(
                    packageName = packageName,
                    price = details.price
                )
            }
            throw e
        } catch (e: PlayException) {
            if (targetVersionCode != null && targetVersionCode > 0L && e !is PlayException.Unauthorized) {
                throw PlayHistoricalVersionUnavailableException(
                    packageName = packageName,
                    targetVersionCode = targetVersionCode,
                    reason = e.message ?: "Google Play rejected historical versionCode=$targetVersionCode"
                )
            }
            throw e
        }
        val files = mapDeliveryFiles(delivery, versionCode)
        val apkFiles = files.filter { !it.isObb && it.url.isNotBlank() }

        if (targetVersionCode != null && targetVersionCode > 0L) {
            if (apkFiles.isEmpty()) {
                throw PlayHistoricalVersionUnavailableException(
                    packageName = packageName,
                    targetVersionCode = targetVersionCode,
                    reason = "Google Play returned no downloadable APK files for versionCode=$targetVersionCode"
                )
            }
            val deliveredVc = delivery.versionCode
            val mismatchedApk = apkFiles.firstOrNull { it.versionCode > 0L && it.versionCode != targetVersionCode }
            if ((deliveredVc > 0L && deliveredVc != targetVersionCode) || mismatchedApk != null) {
                val actualVc = if (deliveredVc > 0L) deliveredVc else (mismatchedApk?.versionCode ?: 0L)
                throw PlayHistoricalVersionUnavailableException(
                    packageName = packageName,
                    targetVersionCode = targetVersionCode,
                    reason = "Google Play returned versionCode=$actualVc instead of requested $targetVersionCode"
                )
            }
        } else if (details != null && !details.isFree && apkFiles.isNotEmpty()) {
            // Record verified purchased paid app version for local re-download history.
            val totalApkSize = apkFiles.sumOf { it.sizeBytes }.takeIf { it > 0L }
                ?: details.size.takeIf { it > 0L }
            PurchasedVersionHistoryStore.recordVersion(
                context = context,
                packageName = packageName,
                versionCode = versionCode,
                versionName = details.versionName.ifBlank { versionCode.toString() },
                releaseDateMillis = System.currentTimeMillis(),
                sizeBytes = totalApkSize
            )
        }

        val apkSplits = apkFiles.size
        val obbCount = files.count { it.isObb }
        logD(
            DELIVERY_TAG,
            "Purchase/License OK pkg=$packageName vc=$versionCode ot=$offerType " +
                "isFree=${details?.isFree} apkSplits=$apkSplits obbs=$obbCount"
        )
        return files
    }

    internal fun mapDeliveryFiles(delivery: Delivery, fallbackVersionCode: Long): List<FileData> {
        val cookieHeader = delivery.downloadAuthCookies
            .filter { it.name.isNotBlank() }
            .joinToString("; ") { "${it.name}=${it.value}" }
            .ifBlank { null }
        val effectiveVersion = delivery.versionCode.takeIf { it > 0L } ?: fallbackVersionCode

        return delivery.files
            .mapNotNull { mapFile(it, effectiveVersion, cookieHeader) }
            // APKs first (base before splits), then OBB expansion files.
            .sortedWith(compareBy({ it.isObb }, { it.isSplit }, { it.obbType }))
    }

    /**
     * Downloads already-mapped APK [files] concurrently into a clean per-package temp
     * folder under `cacheDir/play_downloads/<packageName>`. Returns one `File` per
     * APK input, in the same (base-first) order. OBB entries ([FileData.isObb])
     * are deliberately excluded: they are not APKs and must never be handed to
     * a PackageInstaller session — the install layer places them separately via
     * `ObbInstaller`.
     */
    suspend fun downloadFiles(
        context: Context,
        files: List<FileData>,
        cacheKey: String = "play",
        cancelled: () -> Boolean = { false },
        paused: () -> Boolean = { false },
        onProgress: (fraction: Float, downloaded: Long, total: Long) -> Unit = { _, _, _ -> }
    ): List<File> {
        val perPackageDir = File(
            File(context.cacheDir, CACHE_DIR),
            sanitize(cacheKey).ifBlank { "play" }
        )
        return downloadFilesToDir(
            dir = perPackageDir,
            files = files,
            cacheKey = cacheKey,
            cancelled = cancelled,
            paused = paused,
            onProgress = onProgress
        )
    }

    internal suspend fun downloadFilesToDir(
        dir: File,
        files: List<FileData>,
        cacheKey: String = "play",
        cancelled: () -> Boolean = { false },
        paused: () -> Boolean = { false },
        onProgress: (fraction: Float, downloaded: Long, total: Long) -> Unit = { _, _, _ -> }
    ): List<File> {
        val ordered = files
            .filter { it.url.isNotBlank() && !it.isObb } // OBBs are placed by ObbInstaller
            .sortedWith(compareBy { it.isSplit })
        if (ordered.isEmpty()) throw IOException("No downloadable Play files supplied")

        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Cannot create cache directory ${dir.absolutePath}")
        }
        val targets = ordered.map { File(dir, cacheName(cacheKey, it)) }
        val partTargets = targets.map { File(it.parentFile, "${it.name}.part") }
        val aggregate = AggregateProgress(ordered.map { it.sizeBytes.coerceAtLeast(0L) })

        ordered.forEachIndexed { index, fileData ->
            val target = targets[index]
            val part = partTargets[index]
            if (isCachedAndValid(target, fileData)) {
                val len = target.length()
                aggregate.updateFileTotal(index, len)
                aggregate.update(index, len)
            } else if (part.exists() && part.length() > 0L) {
                aggregate.update(index, part.length())
            }
        }
        val initialSnap = aggregate.snapshot()
        logD(
            DELIVERY_TAG,
            "Downloading ${ordered.size} splits pkg=$cacheKey totalBytes=${aggregate.totalBytes}"
        )
        onProgress(initialSnap.fraction, initialSnap.downloaded, initialSnap.total)

        return try {
            coroutineScope {
                ordered.mapIndexed { index, fileData ->
                    async(Dispatchers.IO) {
                        currentCoroutineContext().ensureActive()
                        downloadOne(
                            file = fileData,
                            target = targets[index],
                            partFile = partTargets[index],
                            cancelled = cancelled,
                            paused = paused,
                            onContentLength = { len -> aggregate.updateFileTotal(index, len) }
                        ) { bytesRead ->
                            val snapshot = aggregate.update(index, bytesRead)
                            onProgress(snapshot.fraction, snapshot.downloaded, snapshot.total)
                        }
                    }
                }.awaitAll()
            }
        } catch (t: Throwable) {
            val isPause = t is DownloadPausedException ||
                (paused() && !cancelled() && t is CancellationException)
            if (isPause) {
                val diskBytes = ordered.indices.sumOf { idx ->
                    val target = targets[idx]
                    val part = partTargets[idx]
                    when {
                        target.exists() && target.length() > 0L -> target.length()
                        part.exists() && part.length() > 0L -> part.length()
                        else -> 0L
                    }
                }
                val totalBytes = aggregate.totalBytes.coerceAtLeast(diskBytes)
                val firstPartPath = partTargets.firstOrNull { it.exists() && it.length() > 0L }?.absolutePath
                    ?: partTargets.firstOrNull()?.absolutePath
                    ?: targets.first().absolutePath
                throw DownloadPausedException(
                    bytesDownloaded = diskBytes,
                    totalBytes = totalBytes,
                    partialFilePath = firstPartPath
                )
            }
            // True cancel or error: remove all completed & partial / verification-failed files.
            targets.forEach { target ->
                runCatching { if (target.exists() && !target.delete()) target.deleteOnExit() }
            }
            partTargets.forEach { part ->
                runCatching { if (part.exists() && !part.delete()) part.deleteOnExit() }
            }
            throw t
        }
    }

    /** Convenience entry point: resolve + concurrent download in one call. */
    suspend fun downloadFromPlay(
        context: Context,
        packageName: String,
        versionCode: Long = 0L,
        offerType: Int = PlaySource.OFFER_TYPE_NORMAL,
        cancelled: () -> Boolean = { false },
        paused: () -> Boolean = { false },
        onProgress: (fraction: Float, downloaded: Long, total: Long) -> Unit = { _, _, _ -> }
    ): DownloadResult {
        val files = resolve(context, packageName, versionCode, offerType)
        val localFiles = downloadFiles(
            context = context,
            files = files,
            cacheKey = packageName,
            cancelled = cancelled,
            paused = paused,
            onProgress = onProgress
        )
        return DownloadResult(files, localFiles)
    }

    // ---------------------------------------------------------------------------------
    // Mapping
    // ---------------------------------------------------------------------------------

    private fun mapFile(file: AppFile, versionCode: Long, cookieHeader: String?): FileData? {
        if (file.url.isBlank()) return null

        // gplayapi's DeliveryMapper maps AndroidAppDeliveryData.getAdditionalFileList()
        // into AppFile.Type.OBB (fileType 0 = main) and AppFile.Type.PATCH
        // (fileType 1 = patch), carrying the entry's own versionCode/url/size/sha1.
        // Carry them to the install layer so ObbInstaller can place them on disk.
        val obbType = when (file.type) {
            AppFile.Type.OBB -> 0
            AppFile.Type.PATCH -> 1
            AppFile.Type.BASE, AppFile.Type.SPLIT -> -1
        }
        val isSplit = file.type == AppFile.Type.SPLIT
        // The OBB versionCode is the one reported by the delivery entry; fall back
        // to the delivery's app version only when the entry omits it (0).
        val effectiveVersion = if (obbType >= 0 && file.versionCode > 0L) {
            file.versionCode
        } else {
            versionCode
        }
        return FileData(
            name = file.name.ifBlank { if (obbType == 0) "main.obb" else "patch.obb" },
            url = file.url,
            sizeBytes = file.size,
            versionCode = effectiveVersion,
            sha1 = file.sha1,
            sha256 = file.sha256,
            isSplit = isSplit,
            splitName = if (isSplit) file.name.removeSuffix(".apk") else null,
            downloadCookie = cookieHeader,
            obbType = obbType
        )
    }

    // ---------------------------------------------------------------------------------
    // Download / verification
    // ---------------------------------------------------------------------------------

    private suspend fun downloadOne(
        file: FileData,
        target: File,
        partFile: File,
        cancelled: () -> Boolean,
        paused: () -> Boolean,
        onContentLength: (Long) -> Unit = {},
        onBytes: (Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        if (isCachedAndValid(target, file)) {
            if (partFile.exists() && !partFile.delete()) partFile.deleteOnExit()
            onContentLength(target.length())
            onBytes(target.length())
            return@withContext target
        }

        val diskLength = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
        if (paused()) {
            throw DownloadPausedException(diskLength, file.sizeBytes, partFile.absolutePath)
        }

        val requestBuilder = Request.Builder()
            .url(file.url)
            .header("User-Agent", USER_AGENT)
        file.downloadCookie?.takeIf { it.isNotBlank() }?.let {
            requestBuilder.header("Cookie", it)
        }
        if (diskLength > 0L) {
            requestBuilder.header("Range", "bytes=$diskLength-")
        }
        val request = requestBuilder.build()

        val algorithm = when {
            file.sha256.isNotBlank() -> "SHA-256"
            file.sha1.isNotBlank() -> "SHA-1"
            else -> null
        }

        var completed = false
        var pausedOut = false
        var targetCreatedByCopy = false
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw HttpStatusException(response.code, "HTTP ${response.code} while downloading ${file.name}")
                }
                val body = response.body
                val isPartial = diskLength > 0L && response.code == 206
                val contentRange = response.header("Content-Range")
                val effectiveOffset = if (isPartial) {
                    val parsedStart = Downloader.parseRangeStartFromContentRange(contentRange)
                    when {
                        parsedStart == null -> diskLength
                        parsedStart == 0L -> 0L
                        parsedStart < diskLength -> {
                            RandomAccessFile(partFile, "rw").use { it.setLength(parsedStart) }
                            parsedStart
                        }
                        else -> diskLength
                    }
                } else {
                    0L
                }
                val appendMode = isPartial && effectiveOffset > 0L
                val totalLength = if (isPartial) {
                    Downloader.parseTotalBytesFromContentRange(contentRange, effectiveOffset, body.contentLength())
                } else {
                    body.contentLength()
                }
                if (totalLength > 0L) onContentLength(totalLength)

                // Re-create empty digest on HTTP 200 restart; pre-hash existing .part bytes on HTTP 206.
                val digest = algorithm?.let { algo ->
                    MessageDigest.getInstance(algo).also { md ->
                        if (appendMode) {
                            preHashPrefix(partFile, effectiveOffset, md)
                        }
                    }
                }

                var readTotal = effectiveOffset
                if (appendMode && readTotal > 0L) {
                    onBytes(readTotal)
                }

                FileOutputStream(partFile, appendMode).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (cancelled()) throw CancellationException("Download cancelled")
                            if (paused()) {
                                out.flush()
                                pausedOut = true
                                throw DownloadPausedException(readTotal, totalLength, partFile.absolutePath)
                            }
                            val chunkSize = DownloadSpeedLimiter.recommendedChunkSize(BUFFER_SIZE)
                            val n = input.read(buffer, 0, chunkSize)
                            if (n == -1) break
                            if (n > 0) {
                                out.write(buffer, 0, n)
                                digest?.update(buffer, 0, n)
                                readTotal += n.toLong()
                                onBytes(readTotal)
                                DownloadSpeedLimiter.acquire(n) { cancelled() || paused() }
                            }
                        }
                        out.flush()
                    }
                }

                if (algorithm != null && digest != null) {
                    val expected = if (algorithm == "SHA-256") file.sha256 else file.sha1
                    val actual = hex(digest.digest())
                    if (!expected.equals(actual, ignoreCase = true)) {
                        throw IOException(
                            "Checksum mismatch for ${file.name}: expected $expected, got $actual"
                        )
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (cancelled()) throw CancellationException("Download cancelled")
            if (target.exists() && !target.delete()) {
                throw IOException("Cannot replace cached APK ${target.absolutePath}")
            }
            if (!partFile.renameTo(target)) {
                targetCreatedByCopy = true
                partFile.inputStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val n = input.read(buffer)
                            if (n == -1) break
                            output.write(buffer, 0, n)
                        }
                        output.flush()
                    }
                }
                if (partFile.exists() && !partFile.delete()) partFile.deleteOnExit()
            }
            onBytes(target.length())
            completed = true
            target
        } finally {
            if (!completed) {
                if (targetCreatedByCopy && target.exists() && !target.delete()) target.deleteOnExit()
                val keepPart = pausedOut || (paused() && !cancelled())
                if (!keepPart) {
                    if (partFile.exists() && !partFile.delete()) partFile.deleteOnExit()
                    if (target.exists() && !target.delete()) target.deleteOnExit()
                }
            }
        }
    }

    private fun preHashPrefix(file: File, byteCount: Long, digest: MessageDigest) {
        if (byteCount <= 0L || !file.exists()) return
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            var remaining = byteCount
            while (remaining > 0L) {
                val maxRead = minOf(buffer.size.toLong(), remaining).toInt()
                val n = input.read(buffer, 0, maxRead)
                if (n <= 0) break
                digest.update(buffer, 0, n)
                remaining -= n.toLong()
            }
        }
    }

    /** Returns true only when a cached file still matches the advertised size and checksum. */
    private fun isCachedAndValid(target: File, file: FileData): Boolean {
        if (!target.exists() || target.length() <= 0L) return false
        if (file.sizeBytes > 0L && target.length() != file.sizeBytes) return false

        val (algorithm, expected) = when {
            file.sha256.isNotBlank() -> "SHA-256" to file.sha256
            file.sha1.isNotBlank() -> "SHA-1" to file.sha1
            else -> return true // no checksum: non-empty file with matching size is enough
        }
        return try {
            val digest = MessageDigest.getInstance(algorithm)
            target.inputStream().use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val n = input.read(buffer)
                    if (n == -1) break
                    if (n > 0) digest.update(buffer, 0, n)
                }
            }
            expected.equals(hex(digest.digest()), ignoreCase = true)
        } catch (_: Throwable) {
            false
        }
    }

    // ---------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------

    internal fun cacheName(cacheKey: String, file: FileData): String {
        val seed = listOf(
            cacheKey,
            file.versionCode.takeIf { it > 0L }?.toString().orEmpty(),
            file.name.ifBlank { "base.apk" }
        ).filter { it.isNotBlank() }.joinToString("_")
        val stem = seed.removeSuffix(".apk").removeSuffix(".APK")
        val clean = sanitize(stem).ifBlank { "play_apk" }
        // Append a deterministic hash when truncated or characters were sanitized so
        // long split APK filenames never collide on the same target cache path.
        val unique = if (clean.length <= 75 && clean == stem) {
            clean
        } else {
            val hash = shortHash("$seed|${file.url}")
            "${clean.take(70)}_$hash"
        }
        return "$unique.apk"
    }

    private fun shortHash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return hex(digest).take(8)
    }

    private fun sanitize(raw: String): String = buildString {
        for (c in raw) {
            if (c.isLetterOrDigit() || c == '.' || c == '-' || c == '_') append(c)
            if (length >= 80) break
        }
    }

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
}
