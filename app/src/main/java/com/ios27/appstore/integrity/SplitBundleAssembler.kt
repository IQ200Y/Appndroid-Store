package com.ios27.appstore.integrity

import android.content.Context
import com.ios27.appstore.installer.root.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Assembles a validated candidate's base APK, split ABI/DPI APKs and OBB
 * assets into one on-disk container plus an install manifest. The actual
 * installation is delegated to the existing RootPackageInstaller, which writes
 * every APK of the bundle into a single PackageInstaller.Session.
 *
 * This only handles packaging/layout — it never edits APK contents.
 */
class SplitBundleAssembler(private val context: Context) {

    data class Bundle(
        val apkFiles: List<File>,   // base first, splits after
        val obbFiles: List<File>,
        val manifest: File
    )

    suspend fun assemble(
        candidate: CandidatePackage,
        cancelled: () -> Boolean = { false },
        onProgress: (fraction: Float) -> Unit = {}
    ): Bundle = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "verified_bundles/${candidate.packageName}")
        dir.mkdirs()
        val urls = listOf(candidate.downloadUrl) + candidate.splitUrls
        val apks = mutableListOf<File>()
        urls.forEachIndexed { index, url ->
            val name = if (index == 0) "${candidate.packageName}.apk"
            else "${candidate.packageName}_split_$index.apk"
            apks += Downloader.download(
                context = context,
                url = url,
                fileName = name,
                cancelled = cancelled
            ) { read, total ->
                val perFile = if (total > 0) read.toFloat() / total else 0f
                onProgress((index + perFile) / urls.size)
            }
        }
        val obbs = candidate.obbUrls.mapIndexed { index, url ->
            Downloader.download(
                context = context,
                url = url,
                fileName = "${candidate.packageName}_obb_$index.obb",
                cancelled = cancelled
            ) { _, _ -> }
        }
        val manifest = File(dir, "install-manifest.json")
        val json = JSONObject().apply {
            put("package_name", candidate.packageName)
            put("version", candidate.version)
            put("apks", JSONArray(apks.map { it.name }))
            put("obbs", JSONArray(obbs.map { it.name }))
        }
        manifest.writeText(json.toString(2))
        Bundle(apks, obbs, manifest)
    }
}
