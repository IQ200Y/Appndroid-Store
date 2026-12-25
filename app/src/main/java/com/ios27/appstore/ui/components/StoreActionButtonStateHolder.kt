package com.ios27.appstore.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.ios27.appstore.data.repository.InstalledAppItem
import com.ios27.appstore.data.repository.InstalledAppsRepository
import com.ios27.appstore.data.repository.UpdatesRepository
import com.ios27.appstore.data.settings.IgnoredUpdatesManager
import com.ios27.appstore.data.settings.PurchasesRepository
import com.ios27.appstore.data.settings.SkippedUpdateEntry
import com.ios27.appstore.installer.root.InstallManager
import com.ios27.appstore.installer.root.InstallSourceTracker
import com.ios27.appstore.installer.root.InstalledPackageMonitor
import com.ios27.appstore.installer.root.InstallerEngine
import kotlinx.coroutines.launch

/**
 * Single app-wide reactive state holder for [IosAppActionButton].
 *
 * Replaces 7 per-button `Flow.map().distinctUntilChanged().collectAsState()` coroutine
 * collectors (42 coroutines per 3-row scroll section) with 7 root-level collectors writing
 * minimal key-by-key diffs into Compose [SnapshotStateMap]s. Because Compose tracks
 * `SnapshotStateMap[packageName]` reads per key, updating one package recomposes ONLY that
 * package's button with ZERO sibling recompositions and ZERO per-button coroutines.
 */
@Stable
class StoreActionButtonStateHolder {
    val transfers: SnapshotStateMap<String, PackageTransferSlice> = mutableStateMapOf()
    val paused: SnapshotStateMap<String, PackagePausedSlice> = mutableStateMapOf()
    val previouslyInstalled: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val launchable: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val availableUpdates: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val installedVersions: SnapshotStateMap<String, Long> = mutableStateMapOf()
    val installedVersionNames: SnapshotStateMap<String, String> = mutableStateMapOf()
    val ownedPackages: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val ignoredUpdates: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val skippedUpdates: SnapshotStateMap<String, SkippedUpdateEntry> = mutableStateMapOf()
    val archivedDelisted: SnapshotStateMap<String, Boolean> = mutableStateMapOf()

    var launchableLoaded: Boolean by mutableStateOf(InstalledPackageMonitor.isLoaded)

    init {
        // Seed synchronously from current snapshots so Frame 0 has zero flicker.
        syncTransfers(InstallManager.progressByPackage.value)
        syncPaused(InstallManager.pausedDownloads.value)
        syncSetDiff(previouslyInstalled, InstallerEngine.previouslyInstalledPackages.value)
        syncSetDiff(launchable, InstalledPackageMonitor.launchablePackages.value)
        launchableLoaded = InstalledPackageMonitor.isLoaded
        syncSetDiff(availableUpdates, UpdatesRepository.availableUpdatePackages.value)
        syncMapDiff(installedVersions, InstalledPackageMonitor.currentInstalledVersions().orEmpty())
        syncInstalledVersionNames(InstalledAppsRepository.installedApps.value)
        syncSetDiff(ownedPackages, PurchasesRepository.ownedPackages.value)
        syncSetDiff(ignoredUpdates, IgnoredUpdatesManager.ignoredPackages.value)
        syncMapDiff(skippedUpdates, IgnoredUpdatesManager.skippedByPackage.value)
        syncSetDiff(archivedDelisted, InstallSourceTracker.archivedDelistedPackages.value)
    }

    internal fun syncInstalledVersionNames(apps: List<InstalledAppItem>) {
        val next = HashMap<String, String>(apps.size)
        for (item in apps) {
            if (item.packageName.isNotBlank() && item.versionName.isNotBlank()) {
                next[item.packageName] = item.versionName
            }
        }
        syncMapDiff(installedVersionNames, next)
    }

    fun isLaunchable(packageName: String, fallbackInstalled: Boolean): Boolean =
        if (!launchableLoaded) fallbackInstalled else launchable[packageName] == true

    internal fun syncTransfers(
        byPkg: Map<String, com.ios27.appstore.installer.root.InstallProgress>
    ) {
        val next = HashMap<String, PackageTransferSlice>(byPkg.size)
        for ((pkg, p) in byPkg) {
            next[pkg] = PackageTransferSlice(
                isMatching = true,
                phase = p.phase,
                progress = p.progress.coerceIn(0f, 1f)
            )
        }
        syncMapDiff(transfers, next)
    }

    internal fun syncPaused(
        byPkg: Map<String, com.ios27.appstore.installer.root.PausedDownloadState>
    ) {
        val next = HashMap<String, PackagePausedSlice>(byPkg.size)
        for ((pkg, p) in byPkg) {
            next[pkg] = PackagePausedSlice(
                isPaused = true,
                progress = p.progress.coerceIn(0f, 1f)
            )
        }
        syncMapDiff(paused, next)
    }

    internal fun <V> syncMapDiff(target: SnapshotStateMap<String, V>, next: Map<String, V>) {
        Snapshot.withMutableSnapshot {
            if (target.isNotEmpty()) {
                val toRemove = ArrayList<String>()
                for (k in target.keys) {
                    if (k !in next) toRemove.add(k)
                }
                for (k in toRemove) {
                    target.remove(k)
                }
            }
            for ((k, v) in next) {
                if (target[k] != v) {
                    target[k] = v
                }
            }
        }
    }

    internal fun syncSetDiff(target: SnapshotStateMap<String, Boolean>, next: Set<String>) {
        Snapshot.withMutableSnapshot {
            if (target.isNotEmpty()) {
                val toRemove = ArrayList<String>()
                for (k in target.keys) {
                    if (k !in next) toRemove.add(k)
                }
                for (k in toRemove) {
                    target.remove(k)
                }
            }
            for (k in next) {
                if (target[k] != true) {
                    target[k] = true
                }
            }
        }
    }
}

val LocalStoreActionButtonState = compositionLocalOf<StoreActionButtonStateHolder?> { null }

@Composable
fun rememberStoreActionButtonStateHolder(): StoreActionButtonStateHolder {
    val holder = remember { StoreActionButtonStateHolder() }
    LaunchedEffect(holder) {
        launch {
            InstallManager.progressByPackage.collect { map ->
                holder.syncTransfers(map)
            }
        }
        launch {
            InstallManager.pausedDownloads.collect { map ->
                holder.syncPaused(map)
            }
        }
        launch {
            InstallerEngine.previouslyInstalledPackages.collect { set ->
                holder.syncSetDiff(holder.previouslyInstalled, set)
            }
        }
        launch {
            InstalledPackageMonitor.launchablePackages.collect { set ->
                holder.syncSetDiff(holder.launchable, set)
                holder.launchableLoaded = InstalledPackageMonitor.isLoaded
            }
        }
        launch {
            UpdatesRepository.availableUpdatePackages.collect { set ->
                holder.syncSetDiff(holder.availableUpdates, set)
            }
        }
        launch {
            InstalledPackageMonitor.installedVersions.collect { map ->
                holder.syncMapDiff(holder.installedVersions, map)
            }
        }
        launch {
            PurchasesRepository.ownedPackages.collect { set ->
                holder.syncSetDiff(holder.ownedPackages, set)
            }
        }
        launch {
            InstalledAppsRepository.installedApps.collect { apps ->
                holder.syncInstalledVersionNames(apps)
            }
        }
        launch {
            IgnoredUpdatesManager.ignoredPackages.collect { set ->
                holder.syncSetDiff(holder.ignoredUpdates, set)
            }
        }
        launch {
            IgnoredUpdatesManager.skippedByPackage.collect { map ->
                holder.syncMapDiff(holder.skippedUpdates, map)
            }
        }
        launch {
            InstallSourceTracker.archivedDelistedPackages.collect { set ->
                holder.syncSetDiff(holder.archivedDelisted, set)
            }
        }
    }
    return holder
}
