package com.ios27.appstore.ui.components

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ios27.appstore.R
import com.ios27.appstore.data.model.AppInfo
import com.ios27.appstore.data.remote.play.GooglePlayAuthManager
import com.ios27.appstore.data.remote.play.PlayDownloader
import com.ios27.appstore.data.remote.play.PlayHistoricalVersionUnavailableException
import com.ios27.appstore.data.repos.AppVersionHistoryItem
import com.ios27.appstore.data.repos.AppVersionHistoryRepository
import com.ios27.appstore.data.repos.DeepArchiveWebEngine
import com.ios27.appstore.data.repos.GitHubReleasesRepository
import com.ios27.appstore.data.repos.PaidOwnershipState
import com.ios27.appstore.data.repos.VersionCompatibilityStatus
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.DownloadSourceId
import com.ios27.appstore.data.settings.PurchasesRepository
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallerEngine
import com.ios27.appstore.installer.root.ResolvedBackend
import com.ios27.appstore.ui.theme.IosFontFamily
import com.ios27.appstore.ui.theme.LocalAppColors
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val VERSION_ROW_SHAPE = RoundedCornerShape(14.dp)

private enum class VersionFilterKind { SOURCE, YEAR }

/**
 * Anchored in-window Liquid Glass Version History popup displaying all available
 * versions across mirrors, F-Droid, and GitHub with localized release dates/times,
 * automatic mirror switching on selection, and safe downgrade handling.
 */
@Composable
fun VersionHistoryPopup(
    expanded: Boolean,
    app: AppInfo,
    ownershipState: PaidOwnershipState? = null,
    onSelectMirror: (DownloadSourceId?) -> Unit,
    onDismissRequest: () -> Unit,
    anchor: IosMorphMenuAnchor? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installerStatus by InstallerEngine.status.collectAsState()
    val authState by GooglePlayAuthManager.authState.collectAsState()
    val ownedPackages by PurchasesRepository.ownedPackages.collectAsState()
    val isDark = LocalAppColors.current.isDark
    val primaryText = if (isDark) Color.White else Color(0xFF000000)
    val secondaryText = if (isDark) Color(0xFFB4B4BC) else Color(0xFF6E6E73)
    val hairline = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val blue = if (isDark) Color(0xFF0A84FF) else Color(0xFF007AFF)
    val green = if (isDark) Color(0xFF30D158) else Color(0xFF24A148)
    val orange = if (isDark) Color(0xFFFF9F0A) else Color(0xFFE66F00)
    val red = if (isDark) Color(0xFFFF453A) else Color(0xFFFF3B30)
    val is64BitOnlyDevice = remember { Build.SUPPORTED_32_BIT_ABIS.isEmpty() }
    val activeLocale = remember(context.resources.configuration) {
        context.resources.configuration.locales.get(0) ?: Locale.getDefault()
    }

    val resolvedOwnership = remember(
        app.packageName,
        app.isFree,
        app.rawPriceMicros,
        app.isOwnedPaidApp,
        ownershipState,
        authState,
        ownedPackages
    ) {
        AppVersionHistoryRepository.resolveOwnershipState(app, ownershipState)
    }

    var reloadNonce by remember(app.packageName) { mutableIntStateOf(0) }
    var isLoading by remember(app.packageName) { mutableStateOf(false) }
    var isLoadingMore by remember(app.packageName) { mutableStateOf(false) }
    var isLoadingDeepArchive by remember(app.packageName) { mutableStateOf(false) }
    var newlyAddedKeys by remember(app.packageName) { mutableStateOf<Set<String>>(emptySet()) }
    var lastAddedCount by remember(app.packageName) { mutableIntStateOf(0) }
    var addedBatchNonce by remember(app.packageName) { mutableIntStateOf(0) }
    var canLoadMore by remember(app.packageName, resolvedOwnership) {
        mutableStateOf(
            resolvedOwnership == PaidOwnershipState.FREE &&
                AppVersionHistoryRepository.getCachedCanLoadMore(app.packageName)
        )
    }
    var hadNetworkError by remember(app.packageName) { mutableStateOf(false) }
    var versions by remember(app.packageName, resolvedOwnership) {
        mutableStateOf(
            if (resolvedOwnership == PaidOwnershipState.FREE) {
                AppVersionHistoryRepository.getCachedHistory(app.packageName).orEmpty()
            } else {
                emptyList()
            }
        )
    }
    var collapsedVersions by remember(app.packageName, resolvedOwnership) {
        mutableStateOf(
            if (resolvedOwnership == PaidOwnershipState.FREE) {
                AppVersionHistoryRepository.getCachedCollapsedHistory(app.packageName)
                    ?: AppVersionHistoryRepository.getCachedHistory(app.packageName).orEmpty()
            } else {
                emptyList()
            }
        )
    }
    var selectedSource by remember(app.packageName) { mutableStateOf<String?>(null) }
    var selectedYear by remember(app.packageName) { mutableStateOf<Int?>(null) }
    var expandedFilterKind by remember(app.packageName) { mutableStateOf<VersionFilterKind?>(null) }
    var pendingDowngradeItem by remember(app.packageName) { mutableStateOf<AppVersionHistoryItem?>(null) }
    var pendingLegacyInstallItem by remember(app.packageName) { mutableStateOf<AppVersionHistoryItem?>(null) }
    val serverCutoffYear = remember { LocalDate.now().year - 2 }
    var resolvingKey by remember(app.packageName) { mutableStateOf<String?>(null) }

    val installedInfo = androidx.compose.runtime.produceState<Pair<Long, String>?>(
        initialValue = null,
        key1 = app.packageName,
        key2 = expanded
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val info = context.packageManager.getPackageInfo(app.packageName, 0)
                val vc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
                else @Suppress("DEPRECATION") info.versionCode.toLong()
                vc to info.versionName.orEmpty()
            }.getOrNull()
        }
    }.value

    fun itemStableKey(item: AppVersionHistoryItem): String =
        "${item.sourceLabel}|${item.versionName}|${item.versionCode}|${item.downloadUrl}|${item.pageUrl}"

    LaunchedEffect(addedBatchNonce) {
        if (addedBatchNonce == 0) return@LaunchedEffect
        delay(2_400L)
        newlyAddedKeys = emptySet()
        lastAddedCount = 0
    }

    LaunchedEffect(expanded, app.packageName, reloadNonce, resolvedOwnership) {
        if (!expanded) {
            pendingDowngradeItem = null
            pendingLegacyInstallItem = null
            isLoadingDeepArchive = false
            newlyAddedKeys = emptySet()
            lastAddedCount = 0
            return@LaunchedEffect
        }
        DeepArchiveWebEngine.ensureContext(context)
        if (resolvedOwnership == PaidOwnershipState.PAID_UNPURCHASED) {
            isLoading = false
            isLoadingDeepArchive = false
            hadNetworkError = false
            versions = emptyList()
            collapsedVersions = emptyList()
            return@LaunchedEffect
        }
        val force = reloadNonce > 0 || resolvedOwnership == PaidOwnershipState.PAID_PURCHASED
        if (force || versions.isEmpty()) {
            isLoading = resolvedOwnership == PaidOwnershipState.FREE
            hadNetworkError = false
            val result = try {
                AppVersionHistoryRepository.fetchHistoryWithStatus(
                    context = context,
                    app = app,
                    forceRefresh = force,
                    ownershipState = resolvedOwnership
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            if (result != null) {
                versions = result.items
                collapsedVersions = result.collapsedItems
                hadNetworkError = result.hadNetworkError
                canLoadMore = result.canLoadMore
            } else {
                hadNetworkError = resolvedOwnership == PaidOwnershipState.FREE
                canLoadMore = false
            }
            isLoading = false
        }

        if (resolvedOwnership == PaidOwnershipState.FREE &&
            !AppVersionHistoryRepository.isDeepArchiveLoaded(app.packageName)
        ) {
            isLoadingDeepArchive = true
            try {
                val beforeKeys = versions.mapTo(HashSet()) { itemStableKey(it) }
                val deep = AppVersionHistoryRepository.fetchDeepArchive(
                    context = context,
                    app = app
                )
                if (deep != null) {
                    val added = deep.items.map(::itemStableKey).filterTo(HashSet()) { it !in beforeKeys }
                    versions = deep.items
                    collapsedVersions = deep.collapsedItems
                    canLoadMore = deep.canLoadMore
                    if (deep.items.isNotEmpty()) {
                        hadNetworkError = false
                    }
                    if (added.isNotEmpty()) {
                        newlyAddedKeys = added
                        lastAddedCount = added.size
                        addedBatchNonce += 1
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            } finally {
                isLoadingDeepArchive = false
            }
        }
    }

    fun loadMoreOlderVersions() {
        if (isLoadingMore || isLoadingDeepArchive || !canLoadMore || resolvedOwnership != PaidOwnershipState.FREE) return
        scope.launch {
            isLoadingMore = true
            val beforeKeys = versions.mapTo(HashSet()) { itemStableKey(it) }
            val result = try {
                AppVersionHistoryRepository.loadMoreHistory(context = context, app = app)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            if (result != null) {
                val added = result.items.map(::itemStableKey).filterTo(HashSet()) { it !in beforeKeys }
                versions = result.items
                collapsedVersions = result.collapsedItems
                canLoadMore = result.canLoadMore
                if (added.isNotEmpty()) {
                    newlyAddedKeys = added
                    lastAddedCount = added.size
                    addedBatchNonce += 1
                }
            }
            isLoadingMore = false
        }
    }

    fun isSameAsInstalled(item: AppVersionHistoryItem): Boolean {
        val (instCode, instName) = installedInfo ?: return false
        if (item.versionCode > 0L && instCode > 0L && item.versionCode == instCode) {
            return true
        }
        if (instName.isNotBlank() && item.versionName.isNotBlank()) {
            val cleanInst = UpdatesRepository.normalizeVersionName(instName.substringBefore('-').substringBefore('+'))
            val cleanItem = UpdatesRepository.normalizeVersionName(item.versionName.substringBefore('-').substringBefore('+'))
            if (cleanItem.isNotEmpty() && cleanItem.equals(cleanInst, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    fun isOlderThanInstalled(item: AppVersionHistoryItem): Boolean {
        val (instCode, instName) = installedInfo ?: return false
        if (instName.isNotBlank() && item.versionName.isNotBlank()) {
            val semCmp = AppVersionHistoryRepository.compareVersionNames(item.versionName, instName)
            if (semCmp != 0) return semCmp < 0
        }
        if (item.versionCode > 0L && instCode > 0L) {
            return item.versionCode < instCode
        }
        return false
    }

    fun isNewerThanInstalled(item: AppVersionHistoryItem): Boolean {
        if (installedInfo == null) return false
        if (isSameAsInstalled(item)) return false
        return !isOlderThanInstalled(item)
    }

    fun startVersionInstall(item: AppVersionHistoryItem, allowDowngrade: Boolean) {
        val key = itemStableKey(item)
        scope.launch {
            if (resolvedOwnership == PaidOwnershipState.PAID_PURCHASED) {
                onSelectMirror(DownloadSourceId.GOOGLE_PLAY)
                resolvingKey = key
                val playFiles = try {
                    PlayDownloader.resolveHistoricalPurchasedVersion(
                        context = context,
                        packageName = app.packageName,
                        targetVersionCode = item.versionCode
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: PlayHistoricalVersionUnavailableException) {
                    null
                } catch (_: Throwable) {
                    null
                }
                resolvingKey = null
                if (playFiles.isNullOrEmpty()) {
                    LiquidGlassNotificationManager.show(
                        message = context.getString(R.string.version_history_play_unavailable),
                        type = LiquidGlassNotificationType.Error
                    )
                    return@launch
                }
                val targetApp = app.copy(
                    versionName = item.versionName,
                    versionCode = item.versionCode,
                    sizeBytes = item.sizeBytes.takeIf { it > 0L } ?: app.sizeBytes,
                    isOwnedPaidApp = true
                )
                InstallManager.installPlayBundle(
                    app = targetApp,
                    files = playFiles,
                    allowDowngrade = allowDowngrade,
                    fromVersionHistory = true
                )
                onDismissRequest()
                return@launch
            }

            // Option 1: Try Google Play DFE for this exact versionCode first on free apps,
            // falling back seamlessly to the host mirror if Play no longer serves it.
            val canTryPlayDfe = resolvedOwnership == PaidOwnershipState.FREE &&
                item.versionCode > 0L &&
                item.mirrorSource != DownloadSourceId.FDROID &&
                item.mirrorSource != DownloadSourceId.IZZYONDROID &&
                !item.sourceLabel.startsWith("GitHub", ignoreCase = true)
            if (canTryPlayDfe) {
                resolvingKey = key
                val playFiles = try {
                    PlayDownloader.resolveFreeHistoricalVersion(
                        context = context,
                        packageName = app.packageName,
                        targetVersionCode = item.versionCode
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
                if (!playFiles.isNullOrEmpty()) {
                    resolvingKey = null
                    onSelectMirror(DownloadSourceId.GOOGLE_PLAY)
                    val targetApp = app.copy(
                        versionName = item.versionName,
                        versionCode = item.versionCode,
                        sizeBytes = item.sizeBytes.takeIf { it > 0L } ?: app.sizeBytes,
                        isFree = true,
                        rawPriceMicros = 0L
                    )
                    InstallManager.installPlayBundle(
                        app = targetApp,
                        files = playFiles,
                        allowDowngrade = allowDowngrade,
                        fromVersionHistory = true
                    )
                    onDismissRequest()
                    return@launch
                }
            }

            resolvingKey = key
            DeepArchiveWebEngine.ensureContext(context)
            val url = try {
                AppVersionHistoryRepository.resolveDownloadUrl(item)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            resolvingKey = null
            if (url.isNullOrBlank()) {
                LiquidGlassNotificationManager.show(
                    message = context.getString(R.string.version_history_resolve_failed),
                    type = LiquidGlassNotificationType.Error
                )
                return@launch
            }

            // Switch the active Mirror pill only once the direct download URL is ready.
            item.mirrorSource?.let { mirror ->
                onSelectMirror(mirror)
            }
            val sourcePrefix = when {
                item.sourceLabel.startsWith("GitHub", true) ->
                    GitHubReleasesRepository.SOURCE_PREFIX + item.sourceLabel.substringAfter("·").trim()
                else -> "fdroid_repo:version_history"
            }
            val ext = item.fileExtension.ifBlank { "apk" }
            val targetApp = app.copy(
                versionName = item.versionName,
                versionCode = item.versionCode,
                sizeBytes = item.sizeBytes,
                apkUrl = url,
                apkName = "${app.packageName}_${item.versionName}.$ext",
                source = sourcePrefix,
                isFree = true,
                rawPriceMicros = 0L
            )
            InstallManager.startDownload(
                app = targetApp,
                forcedSource = item.mirrorSource,
                allowDowngrade = allowDowngrade,
                fromVersionHistory = true
            )
            onDismissRequest()
        }
    }

    IosLiquidGlassMorphMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        anchor = anchor,
        anchorCornerRadiusDp = 14.dp,
        targetCornerRadiusDp = 22.dp,
        horizontalAlignment = MorphMenuAlignment.Start
    ) { maxHeightDp ->
        val cappedMaxHeight = minOf((maxHeightDp - 4.dp).coerceAtLeast(180.dp), 360.dp)
        Column(
            modifier = Modifier
                .width(308.dp)
                .heightIn(max = cappedMaxHeight)
        ) {
            // Compact header matching MirrorPickerPopup
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.version_history_pill_label),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (installedInfo != null) {
                        val instLabel = installedInfo.second.ifBlank { installedInfo.first.toString() }
                        Text(
                            text = stringResource(R.string.version_history_installed_fmt, instLabel),
                            fontSize = 11.sp,
                            color = secondaryText.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (resolvedOwnership == PaidOwnershipState.FREE) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(primaryText.copy(alpha = if (isDark) 0.12f else 0.06f))
                            .clickable(
                                enabled = !isLoading && !isLoadingDeepArchive,
                                role = Role.Button,
                                onClick = { reloadNonce += 1 }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.common_retry),
                            tint = if (isLoading || isLoadingDeepArchive) blue else secondaryText,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(hairline)
            )

            val downgradeTarget = pendingDowngradeItem
            val legacyInstallTarget = pendingLegacyInstallItem
            val hasPurchasedHistoricalVersions = remember(versions, app.versionCode, installedInfo) {
                if (versions.isEmpty()) {
                    false
                } else {
                    val liveVc = app.versionCode
                    val installedVc = installedInfo?.first ?: 0L
                    versions.size >= 2 || versions.any { entry ->
                        entry.versionCode > 0L && (
                            (liveVc > 0L && entry.versionCode != liveVc) ||
                                (installedVc > 0L && entry.versionCode != installedVc)
                            )
                    }
                }
            }
            when {
                resolvedOwnership == PaidOwnershipState.PAID_UNPURCHASED -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 26.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.version_history_paid_unpurchased),
                            color = secondaryText,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                resolvedOwnership == PaidOwnershipState.PAID_PURCHASED && !hasPurchasedHistoricalVersions -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 26.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.version_history_paid_purchased_waiting),
                            color = secondaryText,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                downgradeTarget != null -> {
                    val supportsInPlaceDowngrade =
                        installerStatus.activeBackend == ResolvedBackend.ROOT ||
                            installerStatus.activeBackend == ResolvedBackend.SHIZUKU
                    val downgradeYear = remember(downgradeTarget) {
                        AppVersionHistoryRepository.resolveReleaseDate(downgradeTarget).year
                    }
                    val showServerNote = downgradeYear == null || downgradeYear <= serverCutoffYear
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.downgrade_confirm_title_fmt, downgradeTarget.versionName),
                            color = primaryText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (supportsInPlaceDowngrade) {
                                stringResource(R.string.downgrade_confirm_privileged_msg)
                            } else {
                                stringResource(R.string.downgrade_confirm_standard_msg)
                            },
                            color = secondaryText,
                            fontSize = 12.5.sp,
                            lineHeight = 17.5.sp
                        )
                        if (showServerNote) {
                            Text(
                                text = if (activeLocale.language.equals("ar", ignoreCase = true)) {
                                    "ملاحظة: قد تتوقف النسخ الأقدم من عام ${serverCutoffYear + 1} في التطبيقات المتصلة بالإنترنت أو تطلب تحديثاً من سيرفراتها."
                                } else {
                                    "Note: Versions from $serverCutoffYear or older in online apps may stop working or require updating by their servers."
                                },
                                color = orange.copy(alpha = 0.9f),
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(primaryText.copy(alpha = if (isDark) 0.12f else 0.07f))
                                    .clickable(role = Role.Button) {
                                        pendingDowngradeItem = null
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.common_cancel),
                                    color = primaryText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(red)
                                    .clickable(role = Role.Button) {
                                        pendingDowngradeItem = null
                                        if (supportsInPlaceDowngrade) {
                                            startVersionInstall(downgradeTarget, allowDowngrade = true)
                                        } else {
                                            runCatching {
                                                val uninstallIntent = Intent(Intent.ACTION_DELETE).apply {
                                                    data = Uri.parse("package:${app.packageName}")
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(uninstallIntent)
                                            }
                                            startVersionInstall(downgradeTarget, allowDowngrade = false)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (supportsInPlaceDowngrade) {
                                        stringResource(R.string.version_history_downgrade)
                                    } else {
                                        stringResource(R.string.downgrade_uninstall_and_install)
                                    },
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                            }
                        }
                    }
                }

                legacyInstallTarget != null -> {
                    val isArabic = activeLocale.language.equals("ar", ignoreCase = true)
                    val targetYear = remember(legacyInstallTarget) {
                        AppVersionHistoryRepository.resolveReleaseDate(legacyInstallTarget).year
                    }
                    val displayVer = if (legacyInstallTarget.versionName.startsWith("v", ignoreCase = true)) {
                        legacyInstallTarget.versionName
                    } else {
                        "v${legacyInstallTarget.versionName}"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (isArabic) {
                                "تثبيت $displayVer؟"
                            } else {
                                "Install $displayVer?"
                            },
                            color = primaryText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (isArabic) {
                                val yearPrefix = if (targetYear != null) "هذا الإصدار من عام $targetYear. " else ""
                                "${yearPrefix}قد تتوقف النسخ القديمة من التطبيقات المتصلة بالإنترنت أو تطلب تحديثاً من سيرفراتها، بينما تعمل التطبيقات والألعاب الأوفلاين عادةً بشكل طبيعي."
                            } else {
                                val yearPrefix = if (targetYear != null) "This version is from $targetYear. " else ""
                                "${yearPrefix}Older versions of online apps may stop working or require updating by their servers, while offline apps and games usually work normally."
                            },
                            color = secondaryText,
                            fontSize = 12.5.sp,
                            lineHeight = 17.5.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(primaryText.copy(alpha = if (isDark) 0.12f else 0.07f))
                                    .clickable(role = Role.Button) {
                                        pendingLegacyInstallItem = null
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.common_cancel),
                                    color = primaryText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(blue)
                                    .clickable(role = Role.Button) {
                                        pendingLegacyInstallItem = null
                                        startVersionInstall(legacyInstallTarget, allowDowngrade = false)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.action_install),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                isLoading || (versions.isEmpty() && isLoadingDeepArchive) -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(128.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = blue,
                            strokeWidth = 2.2.dp,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                hadNetworkError && versions.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.version_history_error),
                            color = secondaryText,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(blue)
                                .clickable(role = Role.Button) { reloadNonce += 1 }
                                .padding(horizontal = 16.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.common_retry),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                versions.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 26.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.version_history_empty_mirrors),
                            color = secondaryText,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                else -> {
                    val availableSources = remember(versions) {
                        versions.map { it.sourceLabel }.filter { it.isNotBlank() }.distinct()
                    }
                    val activeSource = selectedSource?.takeIf { it in availableSources }
                    val sourceScopedVersions = remember(versions, collapsedVersions, activeSource) {
                        if (activeSource == null) {
                            collapsedVersions
                        } else {
                            versions.filter { it.sourceLabel == activeSource }
                        }
                    }
                    val availableYears = remember(sourceScopedVersions) {
                        sourceScopedVersions.mapNotNull { item ->
                            AppVersionHistoryRepository.resolveReleaseDate(item).year
                        }.distinct().sortedDescending()
                    }
                    val activeYear = selectedYear?.takeIf { it in availableYears }
                    val hasActiveFilter = activeSource != null || activeYear != null

                    val filteredVersions = remember(sourceScopedVersions, activeYear) {
                        if (activeYear == null) {
                            sourceScopedVersions
                        } else {
                            sourceScopedVersions.filter { item ->
                                AppVersionHistoryRepository.resolveReleaseDate(item).year == activeYear
                            }
                        }
                    }

                    VersionHistoryFilterBar(
                        availableSources = availableSources,
                        availableYears = availableYears,
                        selectedSource = activeSource,
                        selectedYear = activeYear,
                        expandedKind = expandedFilterKind,
                        hasActiveFilter = hasActiveFilter,
                        isDark = isDark,
                        primaryText = primaryText,
                        secondaryText = secondaryText,
                        hairline = hairline,
                        blue = blue,
                        green = green,
                        orange = orange,
                        onToggleKind = { kind ->
                            expandedFilterKind = if (expandedFilterKind == kind) null else kind
                        },
                        onSelectSource = { src ->
                            selectedSource = src
                            expandedFilterKind = null
                        },
                        onSelectYear = { yr ->
                            selectedYear = yr
                            expandedFilterKind = null
                        },
                        onReset = {
                            selectedSource = null
                            selectedYear = null
                            expandedFilterKind = null
                        }
                    )

                    if (resolvedOwnership == PaidOwnershipState.FREE) {
                        val isArabic = activeLocale.language.equals("ar", ignoreCase = true)
                        val barState = when {
                            isLoadingDeepArchive -> 0
                            canLoadMore -> 1
                            else -> 2
                        }
                        val visibleYears = remember(filteredVersions) {
                            filteredVersions.mapNotNull { item ->
                                AppVersionHistoryRepository.resolveReleaseDate(item).year
                            }
                        }
                        val yearSpanLabel = remember(visibleYears) {
                            val minY = visibleYears.minOrNull()
                            val maxY = visibleYears.maxOrNull()
                            when {
                                minY == null || maxY == null -> ""
                                minY == maxY -> "$maxY"
                                else -> "$minY–$maxY"
                            }
                        }
                        val displayedAddedCount = remember(
                            filteredVersions,
                            newlyAddedKeys,
                            lastAddedCount,
                            hasActiveFilter
                        ) {
                            if (lastAddedCount <= 0) {
                                0
                            } else if (!hasActiveFilter) {
                                lastAddedCount
                            } else {
                                filteredVersions.count { itemStableKey(it) in newlyAddedKeys }
                            }
                        }
                        val countPulseScale = remember { Animatable(1f) }
                        LaunchedEffect(addedBatchNonce) {
                            if (addedBatchNonce > 0) {
                                countPulseScale.snapTo(1.12f)
                                countPulseScale.animateTo(
                                    1f,
                                    spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                        }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            AnimatedContent(
                                targetState = barState,
                                transitionSpec = {
                                    (fadeIn(tween(180, delayMillis = 110))) togetherWith
                                        fadeOut(tween(100)) using SizeTransform(clip = true)
                                },
                                label = "archive-top-bar"
                            ) { state ->
                                when (state) {
                                    0 -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 38.dp)
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = blue,
                                                strokeWidth = 1.6.dp,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = if (isArabic) {
                                                    "جارٍ جلب الأرشيف الأقدم..."
                                                } else {
                                                    "Loading older archive..."
                                                },
                                                color = secondaryText,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    1 -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 38.dp)
                                                .padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                val summaryText = if (yearSpanLabel.isNotBlank()) {
                                                    "${filteredVersions.size} · $yearSpanLabel"
                                                } else if (isArabic) {
                                                    "${filteredVersions.size} إصدار"
                                                } else {
                                                    "${filteredVersions.size} versions"
                                                }
                                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                    Text(
                                                        text = summaryText,
                                                        color = secondaryText,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        style = TextStyle(
                                                            fontFamily = IosFontFamily,
                                                            fontFeatureSettings = "tnum",
                                                            textDirection = TextDirection.Ltr
                                                        ),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.graphicsLayer {
                                                            scaleX = countPulseScale.value
                                                            scaleY = countPulseScale.value
                                                        }
                                                    )
                                                }
                                                AnimatedVisibility(
                                                    visible = displayedAddedCount > 0,
                                                    enter = fadeIn(tween(180)),
                                                    exit = fadeOut(tween(260))
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .background(green.copy(alpha = if (isDark) 0.22f else 0.14f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                            Text(
                                                                text = "+$displayedAddedCount",
                                                                color = green,
                                                                fontSize = 10.5.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                style = TextStyle(
                                                                    fontFamily = IosFontFamily,
                                                                    fontFeatureSettings = "tnum"
                                                                ),
                                                                maxLines = 1
                                                            )
                                                        }
                                                    }
                                                }
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .height(27.dp)
                                                    .clip(CircleShape)
                                                    .background(blue.copy(alpha = if (isDark) 0.20f else 0.12f))
                                                    .clickable(
                                                        enabled = !isLoadingMore,
                                                        role = Role.Button
                                                    ) {
                                                        loadMoreOlderVersions()
                                                    }
                                                    .padding(horizontal = 10.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isLoadingMore) {
                                                    CircularProgressIndicator(
                                                        color = blue,
                                                        strokeWidth = 1.8.dp,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                } else {
                                                    Text(
                                                        text = stringResource(R.string.version_history_load_older),
                                                        color = blue,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    else -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 38.dp)
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                text = if (isArabic) {
                                                    "لا توجد إصدارات أخرى متاحة"
                                                } else {
                                                    "There are no more versions available"
                                                },
                                                color = secondaryText.copy(alpha = 0.85f),
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(0.5.dp)
                                    .background(hairline)
                            )
                        }
                    }

                    if (filteredVersions.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.version_history_filter_empty),
                                color = secondaryText,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(blue.copy(alpha = if (isDark) 0.20f else 0.12f))
                                    .clickable(role = Role.Button) {
                                        selectedSource = null
                                        selectedYear = null
                                        expandedFilterKind = null
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.version_history_clear_filters),
                                    color = blue,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false),
                            contentPadding = PaddingValues(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(
                                items = filteredVersions,
                                key = { itemStableKey(it) },
                                contentType = { "version-row" }
                            ) { item ->
                                val rowKey = itemStableKey(item)
                                val isInstalled = isSameAsInstalled(item)
                                val isDowngrade = !isInstalled && isOlderThanInstalled(item)
                                val isUpdate = isNewerThanInstalled(item)
                                val isBusy = resolvingKey == rowKey
                                val isNewlyAdded = rowKey in newlyAddedKeys
                                val resolvedDate = remember(
                                    item.releaseTimeMs,
                                    item.dateText,
                                    item.isDateReliableForYearFilter
                                ) {
                                    AppVersionHistoryRepository.resolveReleaseDate(item)
                                }
                                val compatibilityStatus = remember(
                                    item.minSdk,
                                    item.abiTag,
                                    resolvedDate.year,
                                    isInstalled
                                ) {
                                    if (isInstalled) {
                                        VersionCompatibilityStatus.COMPATIBLE
                                    } else {
                                        AppVersionHistoryRepository.evaluateDeviceCompatibility(
                                            item = item,
                                            resolvedYear = resolvedDate.year
                                        )
                                    }
                                }
                                val isOlderServerRisk = !isInstalled &&
                                    resolvedDate.year != null &&
                                    resolvedDate.year <= serverCutoffYear
                                VersionHistoryRow(
                                    item = item,
                                    datePart = resolvedDate.dateText,
                                    isInstalled = isInstalled,
                                    isUpdate = isUpdate,
                                    isDowngrade = isDowngrade,
                                    compatibilityStatus = compatibilityStatus,
                                    isOlderServerRisk = isOlderServerRisk,
                                    isBusy = isBusy,
                                    isAnyBusy = resolvingKey != null,
                                    isNewlyAdded = isNewlyAdded,
                                    is64BitOnlyDevice = is64BitOnlyDevice,
                                    isArabic = activeLocale.language.equals("ar", ignoreCase = true),
                                    isDark = isDark,
                                    primaryText = primaryText,
                                    secondaryText = secondaryText,
                                    blue = blue,
                                    green = green,
                                    orange = orange,
                                    red = red,
                                    onClick = {
                                        if (isInstalled) return@VersionHistoryRow
                                        if (isDowngrade) {
                                            pendingLegacyInstallItem = null
                                            pendingDowngradeItem = item
                                        } else if (isOlderServerRisk) {
                                            pendingDowngradeItem = null
                                            pendingLegacyInstallItem = item
                                        } else {
                                            startVersionInstall(item, allowDowngrade = false)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun resolveMirrorSourceColor(
    sourceLabel: String,
    mirrorSource: DownloadSourceId?,
    blue: Color,
    green: Color,
    orange: Color,
    fallback: Color
): Color {
    val lower = sourceLabel.trim().lowercase(Locale.US)
    return when {
        mirrorSource == DownloadSourceId.APKPURE || lower.contains("apkpure") -> green
        mirrorSource == DownloadSourceId.APTOIDE || lower.contains("aptoide") -> orange
        mirrorSource == DownloadSourceId.UPTODOWN || lower.contains("uptodown") -> blue
        else -> fallback
    }
}

private data class MetadataToken(
    val text: String,
    val color: Color,
    val fontWeight: FontWeight = FontWeight.Normal
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VersionHistoryRow(
    item: AppVersionHistoryItem,
    datePart: String,
    isInstalled: Boolean,
    isUpdate: Boolean,
    isDowngrade: Boolean,
    compatibilityStatus: VersionCompatibilityStatus,
    isOlderServerRisk: Boolean,
    isBusy: Boolean,
    isAnyBusy: Boolean,
    isNewlyAdded: Boolean,
    is64BitOnlyDevice: Boolean,
    isArabic: Boolean,
    isDark: Boolean,
    primaryText: Color,
    secondaryText: Color,
    blue: Color,
    green: Color,
    orange: Color,
    red: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val isHardIncompatible = !isInstalled && (
        compatibilityStatus == VersionCompatibilityStatus.INCOMPATIBLE_ANDROID_VERSION ||
            compatibilityStatus == VersionCompatibilityStatus.INCOMPATIBLE_ABI
        )
    val isLikelyIncompatible = !isInstalled &&
        compatibilityStatus == VersionCompatibilityStatus.LIKELY_TOO_OLD_FOR_DEVICE
    val dimFactor = when {
        isHardIncompatible -> 0.46f
        isLikelyIncompatible -> 0.58f
        else -> 1f
    }

    val enterProgress = remember(isNewlyAdded) {
        if (isNewlyAdded) Animatable(0f) else null
    }
    LaunchedEffect(enterProgress) {
        enterProgress?.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
    }
    val animValue = enterProgress?.value ?: 1f

    val rowBg = when {
        pressed && !isHardIncompatible -> if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
        animValue < 0.99f -> blue.copy(alpha = (1f - animValue) * 0.12f)
        else -> Color.Transparent
    }
    val metadataStyle = TextStyle(
        fontFamily = IosFontFamily,
        fontFeatureSettings = "tnum",
        textDirection = TextDirection.Ltr
    )

    val bitArch = remember(item.abiTag) {
        AppVersionHistoryRepository.formatBitArchitecture(item.abiTag)
    }
    val isAbiIncompatible = compatibilityStatus == VersionCompatibilityStatus.INCOMPATIBLE_ABI
    val isAndroidIncompatible = compatibilityStatus == VersionCompatibilityStatus.INCOMPATIBLE_ANDROID_VERSION
    val is32BitWarning = remember(item.abiTag, is64BitOnlyDevice) {
        is64BitOnlyDevice && AppVersionHistoryRepository.is32BitOnly(item.abiTag)
    }
    val minAndroidLabel = remember(item.minSdk) {
        AppVersionHistoryRepository.formatMinSdkLabel(item.minSdk)
    }
    val sourceColor = resolveMirrorSourceColor(
        sourceLabel = item.sourceLabel,
        mirrorSource = item.mirrorSource,
        blue = blue,
        green = green,
        orange = orange,
        fallback = secondaryText
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = animValue * dimFactor
                translationY = (1f - animValue) * 18f
            }
            .clip(VERSION_ROW_SHAPE)
            .background(rowBg)
            .clickable(
                enabled = !isInstalled && !isHardIncompatible && !isAnyBusy,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = if (item.versionName.startsWith("v", ignoreCase = true)) {
                            item.versionName
                        } else {
                            "v${item.versionName}"
                        },
                        color = if (isHardIncompatible) secondaryText else primaryText,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(
                            fontFamily = IosFontFamily,
                            fontFeatureSettings = "tnum",
                            textDirection = TextDirection.Ltr
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (isInstalled) {
                    Text(
                        text = stringResource(R.string.version_history_installed_label),
                        color = green,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

            val tokens = buildList {
                if (datePart.isNotBlank()) {
                    add(MetadataToken(datePart, secondaryText))
                }
                if (item.sizeBytes > 0L) {
                    add(MetadataToken(InstalledAppsRepository.formatApkSize(item.sizeBytes), secondaryText))
                }
                if (bitArch.isNotBlank()) {
                    add(
                        MetadataToken(
                            text = bitArch,
                            color = when {
                                isAbiIncompatible -> red
                                is32BitWarning -> orange
                                else -> secondaryText
                            },
                            fontWeight = if (isAbiIncompatible || is32BitWarning) FontWeight.Medium else FontWeight.Normal
                        )
                    )
                }
                if (minAndroidLabel.isNotBlank()) {
                    add(
                        MetadataToken(
                            text = minAndroidLabel,
                            color = if (isAndroidIncompatible) red else secondaryText,
                            fontWeight = if (isAndroidIncompatible) FontWeight.Medium else FontWeight.Normal
                        )
                    )
                }
                if (item.sourceLabel.isNotBlank()) {
                    add(
                        MetadataToken(
                            text = item.sourceLabel,
                            color = sourceColor,
                            fontWeight = if (sourceColor != secondaryText) FontWeight.SemiBold else FontWeight.Normal
                        )
                    )
                }
            }
            if (tokens.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    tokens.forEachIndexed { index, token ->
                        if (index > 0) {
                            Text(
                                text = "·",
                                color = secondaryText.copy(alpha = 0.7f),
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                                maxLines = 1
                            )
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = token.text,
                                color = token.color,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                                fontWeight = token.fontWeight,
                                style = metadataStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (isHardIncompatible || isLikelyIncompatible) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        isHardIncompatible && isArabic -> "غير متوافق مع هاتفك"
                        isHardIncompatible -> "Not compatible with your phone"
                        isArabic -> "غالباً غير متوافق مع هاتفك"
                        else -> "Likely incompatible with your phone"
                    },
                    color = if (isHardIncompatible) red else orange,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (isOlderServerRisk) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (isArabic) {
                        "قد تتطلب ميزات الإنترنت إصداراً أحدث"
                    } else {
                        "Online features may require a newer version"
                    },
                    color = secondaryText.copy(alpha = 0.85f),
                    fontSize = 10.8.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!isHardIncompatible) {
            Spacer(Modifier.width(10.dp))

            if (isBusy) {
                CircularProgressIndicator(
                    color = blue,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else if (isInstalled) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.version_history_installed_label),
                    tint = green,
                    modifier = Modifier.size(17.dp)
                )
            } else {
                Text(
                    text = when {
                        isDowngrade -> stringResource(R.string.version_history_downgrade)
                        isUpdate -> stringResource(R.string.store_update_pill_action)
                        else -> stringResource(R.string.action_install)
                    },
                    color = if (isLikelyIncompatible) secondaryText else blue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun VersionHistoryFilterBar(
    availableSources: List<String>,
    availableYears: List<Int>,
    selectedSource: String?,
    selectedYear: Int?,
    expandedKind: VersionFilterKind?,
    hasActiveFilter: Boolean,
    isDark: Boolean,
    primaryText: Color,
    secondaryText: Color,
    hairline: Color,
    blue: Color,
    green: Color,
    orange: Color,
    onToggleKind: (VersionFilterKind) -> Unit,
    onSelectSource: (String?) -> Unit,
    onSelectYear: (Int?) -> Unit,
    onReset: () -> Unit
) {
    val allLabel = stringResource(R.string.version_history_filter_all)
    val chipBg = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val activeChipBg = blue.copy(alpha = if (isDark) 0.22f else 0.12f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isSourceActive = selectedSource != null || expandedKind == VersionFilterKind.SOURCE
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(if (selectedSource != null) activeChipBg else chipBg)
                    .clickable(role = Role.Button) { onToggleKind(VersionFilterKind.SOURCE) }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = stringResource(
                        R.string.version_history_filter_source_fmt,
                        selectedSource ?: allLabel
                    ),
                    color = if (isSourceActive) blue else primaryText,
                    fontSize = 11.5.sp,
                    fontWeight = if (selectedSource != null) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (isSourceActive) blue else secondaryText,
                    modifier = Modifier.size(13.dp)
                )
            }

            val isYearActive = selectedYear != null || expandedKind == VersionFilterKind.YEAR
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(if (selectedYear != null) activeChipBg else chipBg)
                    .clickable(role = Role.Button) { onToggleKind(VersionFilterKind.YEAR) }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = stringResource(
                        R.string.version_history_filter_year_fmt,
                        selectedYear?.toString() ?: allLabel
                    ),
                    color = if (isYearActive) blue else primaryText,
                    fontSize = 11.5.sp,
                    fontWeight = if (selectedYear != null) FontWeight.SemiBold else FontWeight.Medium,
                    style = TextStyle(
                        fontFamily = IosFontFamily,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (isYearActive) blue else secondaryText,
                    modifier = Modifier.size(13.dp)
                )
            }

            if (hasActiveFilter) {
                Box(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onReset)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.version_history_filter_reset),
                        color = blue,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = expandedKind != null,
            enter = expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            ) + fadeIn(),
            exit = shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            ) + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 10.dp, end = 10.dp, bottom = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (expandedKind) {
                    VersionFilterKind.SOURCE -> {
                        VersionFilterOptionPill(
                            label = allLabel,
                            selected = selectedSource == null,
                            isLtrToken = false,
                            chipBg = chipBg,
                            activeChipBg = activeChipBg,
                            primaryText = primaryText,
                            blue = blue,
                            onClick = { onSelectSource(null) }
                        )
                        availableSources.forEach { src ->
                            val accent = resolveMirrorSourceColor(
                                sourceLabel = src,
                                mirrorSource = null,
                                blue = blue,
                                green = green,
                                orange = orange,
                                fallback = primaryText
                            )
                            val pillActiveBg = if (accent != primaryText) {
                                accent.copy(alpha = if (isDark) 0.22f else 0.14f)
                            } else {
                                activeChipBg
                            }
                            VersionFilterOptionPill(
                                label = src,
                                selected = selectedSource == src,
                                isLtrToken = true,
                                chipBg = chipBg,
                                activeChipBg = pillActiveBg,
                                primaryText = accent,
                                blue = if (accent != primaryText) accent else blue,
                                onClick = { onSelectSource(src) }
                            )
                        }
                    }

                    VersionFilterKind.YEAR -> {
                        VersionFilterOptionPill(
                            label = allLabel,
                            selected = selectedYear == null,
                            isLtrToken = false,
                            chipBg = chipBg,
                            activeChipBg = activeChipBg,
                            primaryText = primaryText,
                            blue = blue,
                            onClick = { onSelectYear(null) }
                        )
                        availableYears.forEach { yr ->
                            VersionFilterOptionPill(
                                label = yr.toString(),
                                selected = selectedYear == yr,
                                isLtrToken = true,
                                chipBg = chipBg,
                                activeChipBg = activeChipBg,
                                primaryText = primaryText,
                                blue = blue,
                                onClick = { onSelectYear(yr) }
                            )
                        }
                    }

                    null -> Unit
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(hairline)
        )
    }
}

@Composable
private fun VersionFilterOptionPill(
    label: String,
    selected: Boolean,
    isLtrToken: Boolean,
    chipBg: Color,
    activeChipBg: Color,
    primaryText: Color,
    blue: Color,
    onClick: () -> Unit
) {
    val pillTextStyle = TextStyle(
        fontFamily = IosFontFamily,
        fontSize = 11.5.sp,
        lineHeight = 14.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        fontFeatureSettings = "tnum",
        textDirection = if (isLtrToken) TextDirection.Ltr else TextDirection.Content
    )
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(if (selected) activeChipBg else chipBg)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isLtrToken) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = label,
                    color = if (selected) blue else primaryText,
                    style = pillTextStyle,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            Text(
                text = label,
                color = if (selected) blue else primaryText,
                style = pillTextStyle,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
