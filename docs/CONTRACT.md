# iOS 27 App Store — SHARED ARCHITECTURE CONTRACT (v1.0)

This document is the single source of truth for all parallel workers. **Every signature below is FIXED.** Other workers are writing code against these exact names at the same time. Do not rename, reorder parameters, or change visibility. If you need something not defined here, add it *inside your own owned files* and note it in your report — do not edit another worker's area.

## Product / design decisions (locked)

- Product/brand name stays **"iOS 27 App Store"**; applicationId/namespace stays `com.ios27.appstore`; module APK name stays `iOS27AppStore.apk`.
- **Visual design target = Apple's publicly documented iOS 26 "Liquid Glass" design language** (WWDC 2025 materials, HIG, translucent frosted capsules, specular rims, squircle icons, floating tab bar). Do NOT claim "pixel-accurate iOS 27" anywhere. README must say "based on documented iOS 26 Liquid Glass."
- Target Android 17 / API 37 as requested (`compileSdk 37`, `targetSdk 37`), `minSdk 26`.
- **All AGSL / RenderEffect usage must be guarded** by `Build.VERSION.SDK_INT` checks (RuntimeShader = API 33+, RenderEffect blur = API 31+) and fall back to a plain translucent scrim on older APIs, in power-saving mode, or if shader creation throws. No crashes, no TODO stubs.

## Exact package layout + file ownership

```
app/src/main/java/com/ios27/appstore/
├── MainActivity.kt                      [W7 app-entry]
├── AppApplication.kt                    [W7]
├── navigation/AppNavigation.kt          [W7]
├── xposed/StoreLinkHook.kt              [W7]  (+ assets/xposed_init [W7])
├── data/                                 [W2 data-layer]  (entire subtree)
│   ├── model/Models.kt
│   ├── local/{AppEntity.kt,AppDao.kt,AppDatabase.kt,Converters.kt}
│   ├── remote/{FdroidApi.kt,CatalogApi.kt,NetworkModule.kt}
│   └── repository/{AppRepository.kt,DefaultAppRepository.kt,RepositoryProvider.kt}
├── installer/                            [W3 installer]  (entire subtree)
│   └── root/{InstallPhase.kt,InstallProgress.kt,Downloader.kt,
│             RootPackageInstaller.kt,InstallManager.kt,InstallResultReceiver.kt}
├── ui/theme/                             [W4 theme-shaders]
│   ├── Color.kt, Type.kt, Theme.kt
├── ui/shaders/                           [W4]
│   └── LiquidGlass.kt
├── ui/components/                        [W5 components]  (entire subtree)
└── ui/screens/                           [W6 screens]  (entire subtree)

[W1 build-config] owns: settings.gradle.kts, build.gradle.kts, gradle.properties,
  gradle/wrapper/gradle-wrapper.properties, app/build.gradle.kts,
  app/proguard-rules.pro, app/src/main/AndroidManifest.xml
[W8 ksu-packaging] owns: module/** , build_module.sh, README.md
```

**Nobody edits files outside their ownership list.** No build/verification tooling exists in this environment (no SDK/Gradle/javac 17); produce source only and do static consistency checks.

## GLOBAL DATA CONTRACT (package `com.ios27.appstore.data.model`) — owner W2

```kotlin
enum class InstallState { GET, OPEN, UPDATE, CLOUD, DOWNLOADING, INSTALLING, ERROR }

data class AppInfo(
    val packageName: String,
    val name: String,
    val developer: String = "",
    val iconUrl: String? = null,
    val featuredImageUrl: String? = null,
    val screenshots: List<String> = emptyList(),
    val summary: String = "",
    val description: String = "",
    val changelog: String = "",
    val versionName: String = "",
    val versionCode: Long = 0L,
    val sizeBytes: Long = 0L,
    val rating: Float = 0f,
    val ratingCount: Long = 0L,
    val category: String = "",
    val ageRating: String = "4+",
    val chartRank: Int = 0,
    val languages: String = "EN",
    val permissions: List<String> = emptyList(),
    val apkUrl: String? = null,
    val apkName: String = "",
    val source: String = "fdroid",
    val updatedAt: Long = 0L,
    val isInstalled: Boolean = false,
    val installState: InstallState = InstallState.GET
)

data class EditorialStory(
    val id: String,
    val label: String,            // "APP OF THE DAY" / "GAME OF THE DAY" / "COLLECTION"
    val title: String,
    val subtitle: String,
    val backgroundImageUrl: String? = null,
    val app: AppInfo,
    val body: String = ""
)
```

## GLOBAL REPOSITORY CONTRACT (package `com.ios27.appstore.data.repository`) — owner W2

```kotlin
interface AppRepository {
    fun observeCatalog(): kotlinx.coroutines.flow.Flow<List<AppInfo>>
    suspend fun refreshCatalog(): Result<Unit>
    suspend fun getApp(packageName: String): AppInfo?
    suspend fun getFeatured(): List<EditorialStory>
    suspend fun getTopFree(category: String, games: Boolean): List<AppInfo>
    suspend fun search(query: String): List<AppInfo>
    suspend fun getInstalledApps(): List<AppInfo>
    suspend fun getAvailableUpdates(): List<AppInfo>
}

object RepositoryProvider {
    fun repository(context: android.content.Context): AppRepository
}
```

Implementation requirements for W2:
- Primary source: IzzyOnDroid/F-Droid `index-v1.json` (base `https://apt.izzysoft.de/fdroid/repo/`), parse real package names, names, summaries, descriptions, icons (`<repo>/icons/<icon>`), screenshots (`<repo>/screenshots/<pkg>/...`), versions (apkName, versionName, versionCode, size, hash), categories, changelogs. Build `apkUrl = base + apkName`.
- Secondary source: generic JSON/REST adapter `CatalogApi` (extensible, documented in code) merged with primary.
- Room `AppDatabase`/`AppDao`/`AppEntity`/`Converters` local cache; `observeCatalog()` emits DB values; `refreshCatalog()` fetches + upserts.
- `getInstalledApps()`/`getAvailableUpdates()` use `PackageManager` (`getInstalledPackages`, version comparison) and map to `AppInfo` with correct `InstallState` (OPEN / UPDATE / CLOUD).
- Graceful offline behavior: cached data still emitted; network failures return `Result.failure` but never crash.

## GLOBAL INSTALLER CONTRACT (package `com.ios27.appstore.installer.root`) — owner W3

```kotlin
enum class InstallPhase { IDLE, DOWNLOADING, INSTALLING, SUCCESS, FAILED, CANCELLED }

data class InstallProgress(
    val packageName: String,
    val phase: InstallPhase,
    val progress: Float,        // 0f..1f
    val message: String = ""
)

object InstallManager {
    val progress: kotlinx.coroutines.flow.StateFlow<InstallProgress>
    fun install(app: AppInfo)                       // single APK: stream download -> install
    fun installBundle(app: AppInfo, apkUris: List<android.net.Uri>) // .apks/.xapk multi-part
    fun uninstall(packageName: String)
    fun open(packageName: String): Boolean
    fun cancel()
    fun updateAll(apps: List<AppInfo>)
}
```

W3 requirements:
- `RootPackageInstaller`: `PackageInstaller` session `SessionParams.MODE_FULL_INSTALL`, stream bytes per APK with byte progress; result via `PendingIntent`/`BroadcastReceiver` registered at runtime (receiver declared in manifest by W1: `com.ios27.appstore.installer.root.InstallResultReceiver`). Support single APK and multi-part APKS/XAPK (open ZIP, enumerate `*.apk`, write each).
- Fallback: `libsu` `Shell.su("pm install -r <path>")` when `PackageInstaller` is unavailable or permission denied. Use `libsu` core API (`com.topjohnwu.superuser.Shell`).
- `Downloader`: OkHttp streaming with byte-read progress feeding `InstallManager.progress`.
- `open()` uses `PackageManager.getLaunchIntentForPackage`. `uninstall()` uses `PackageInstaller.uninstall` with fallback `pm uninstall`.
- NO `TODO`, NO stub functions — every declared function fully implemented. Progress must be real.

## GLOBAL UI CONTRACTS

### Shader (package `com.ios27.appstore.ui.shaders`) — owner W4

```kotlin
enum class GlassVariant { REGULAR, CLEAR }

fun androidx.compose.ui.Modifier.liquidGlass(
    variant: GlassVariant = GlassVariant.REGULAR,
    cornerRadius: androidx.compose.ui.unit.Dp = 22.dp,
    rimIntensity: Float = 0.6f,
    enabled: Boolean = true
): androidx.compose.ui.Modifier
```
Implemented as a `@Composable` extension in `LiquidGlass.kt` (see "Addendum v2 documentation sync" below): backdrop blur is supplied by **Haze 1.1.1** (`LocalHazeState` + `Modifier.hazeChild` with `HazeMaterials.regular()/ultraThin()`) — a genuine live-backdrop blur. AGSL `RuntimeShader` is restricted to a dedicated specular-rim / chromatic-edge overlay drawn above the haze background and below children; do NOT apply a full-glass `RenderEffect` blur (the old self-frosting bug). Guarded by `Build.VERSION.SDK_INT` (RuntimeShader = API 33+) with a plain-scrim fallback on older APIs, power-save mode, or shader failure. HONEST LIMITATION: the AGSL layer is a stylized rim/chromatic tint, NOT true pixel-level refraction of the backdrop through a lens. Must also expose a non-composable-safe fallback path.

### Theme (package `com.ios27.appstore.ui.theme`) — owner W4
`Color.kt`, `Type.kt`, `Theme.kt`: define `AppTheme` composable, `Typography` with large title 34.sp Bold letterSpacing -0.02em, tabular figures where used, iOS-like system colors + dark mode. Material3 with defaults stripped/overridden.

### Components (package `com.ios27.appstore.ui.components`) — owner W5
Provide EXACT signatures (screens worker codes against these):
```kotlin
@Composable fun SquircleAppIcon(url: String?, name: String, size: androidx.compose.ui.unit.Dp, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier)
@Composable fun GetButton(app: AppInfo, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier)
@Composable fun SectionHeader(title: String, actionLabel: String? = null, onAction: () -> Unit = {})
@Composable fun CategoryPills(categories: List<String>, selected: String, onSelect: (String) -> Unit)
@Composable fun ChartRow(title: String, apps: List<AppInfo>, onAppClick: (AppInfo) -> Unit)
@Composable fun HeroCard(story: EditorialStory, onClick: () -> Unit, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier)
@Composable fun MetricsBar(app: AppInfo)
@Composable fun ScreenshotCarousel(screenshots: List<String>)
@Composable fun RatingsSection(app: AppInfo)
@Composable fun InfoTable(app: AppInfo)
@Composable fun LiquidGlassTabBar(
    selectedTab: Int, onTab: (Int) -> Unit, onSearch: () -> Unit,
    collapsed: Boolean, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier
)
@Composable fun SearchOverlay(
    query: String, onQueryChange: (String) -> Unit, results: List<AppInfo>,
    onDismiss: () -> Unit, onAppClick: (AppInfo) -> Unit, categories: List<String>
)
@Composable fun AccountSheet(
    updates: List<AppInfo>, installed: List<AppInfo>, onDismiss: () -> Unit,
    onUpdate: (AppInfo) -> Unit, onUpdateAll: () -> Unit,
    onUninstall: (AppInfo) -> Unit, onOpen: (AppInfo) -> Unit
)
```
`GetButton` must render GET/OPEN/UPDATE/CLOUD and morph into an animated circular progress ring with a centered square Stop icon driven by `InstallManager.progress`; call `InstallManager.install/open/cancel`. Tab bar (EXACT): **3 capsule pills (Today, Games, Apps) + 1 detached circular Search orb** — three in-capsule tabs and one separate orb, never a fourth in-capsule tab. Active pill indicator, iOS HIG spacing, floating capsule, spring-morph collapsed state (`Spring.DampingRatioNoBouncy` / `StiffnessMediumLow`). All press states 0.96f scale.

### Screens (package `com.ios27.appstore.ui.screens`) — owner W6
Provide EXACT signatures (app-entry worker wires these):
```kotlin
@Composable fun TodayScreen(repository: AppRepository, onOpenApp: (AppInfo) -> Unit, onOpenStory: (EditorialStory) -> Unit, onOpenAccount: () -> Unit)
@Composable fun GamesScreen(repository: AppRepository, onOpenApp: (AppInfo) -> Unit, onOpenAccount: () -> Unit)
@Composable fun AppsScreen(repository: AppRepository, onOpenApp: (AppInfo) -> Unit, onOpenAccount: () -> Unit)
@Composable fun AppDetailScreen(packageName: String, repository: AppRepository, onBack: () -> Unit)
@Composable fun ArticleScreen(story: EditorialStory, onClose: () -> Unit, onOpenApp: (AppInfo) -> Unit)
```
Shared element / hero expansion, date header (`MONDAY, NOVEMBER 16`), 34.sp "Today" title, profile avatar, editorial hero cards, category pills, carousels, Top Charts (3 ranked columns), product page (118dp squircle icon, metrics bar, What's New, screenshot lightbox, ratings histogram, privacy table). Scroll-reactive collapse of tab bar via `collapsed` callback state hoisted to app-entry worker.

### Navigation (package `com.ios27.appstore.navigation`) — owner W7
```kotlin
object Routes {
    const val TODAY = "today"; const val GAMES = "games"; const val APPS = "apps"
    const val DETAIL = "detail/{packageName}"; fun detail(pkg: String) = "detail/$pkg"
    const val ARTICLE = "article"   // pass story via savedStateHandle/argument model, document it
}
@Composable fun AppNavigation(repository: AppRepository)
```
`MainActivity` handles `market://details?id=...` and `https://play.google.com/store/apps/details?id=...` deep links (manifest intent-filters owned by W1) and navigates to `Routes.detail(pkg)`.

## GLOBAL BUILD CONTRACT — owner W1

- Kotlin 2.0.21, AGP 8.7.3, Gradle wrapper 8.9, Compose BOM 2024.12.01, Compose compiler extension plugin `org.jetbrains.kotlin.plugin.compose` v2.0.21.
- `compileSdk 37`, `targetSdk 37`, `minSdk 26`; `applicationId "com.ios27.appstore"`.
- Dependencies: activity-compose, lifecycle-runtime-ktx + lifecycle-viewmodel-compose, navigation-compose 2.8.5, material3, coil-compose 2.6.0, room-runtime/room-ktx 2.6.1 (+ KSP 2.0.21-1.0.25), retrofit 2.11.0 + converter-gson, okhttp 4.12.0, gson 2.11.0, kotlinx-coroutines-android 1.9.0, `com.github.topjohnwu.libsu:core:6.0.0`, `de.robv.android.xposed:api:82` as `compileOnly`.
- Manifest: INTERNET, INSTALL_PACKAGES, DELETE_PACKAGES, PACKAGE_USAGE_STATS, QUERY_ALL_PACKAGES, REQUEST_INSTALL_PACKAGES, READ_EXTERNAL_STORAGE/MANAGE_EXTERNAL_STORAGE; `<queries>` for market/play; intent-filters for market:// and play.google.com; receiver `com.ios27.appstore.installer.root.InstallResultReceiver`; `android:sharedUserId` NOT used.
- Xposed: `assets/xposed_init` (owner W7) contains `com.ios27.appstore.xposed.StoreLinkHook`.

## KERNELSU MODULE CONTRACT — owner W8

`module/module.prop` (id=ios27appstore), `module/customize.sh` (setPermissions, place APK to `system/priv-app/iOS27AppStore/iOS27AppStore.apk`), `module/post-fs-data.sh`, `module/service.sh`, `module/system/etc/permissions/privapp-permissions-ios27appstore.xml` (all 6 required permissions), `module/system/priv-app/iOS27AppStore/` (APK injected at build time), `build_module.sh` (builds release APK with gradlew, copies it in, zips to `iOS27AppStore-KSU.zip`), `README.md` (build + flash instructions; states visual design based on documented iOS 26 Liquid Glass; notes SDK 37 preview requirement and that build verification needs local Android SDK), `.github/workflows/build-ksu-module.yml` (CI build + artifact upload; see Addendum v2).

---

## ADDENDUM v2 — DOCUMENTATION SYNC (authoritative supplement)

This section records the remediation decisions of `docs/CONTRACT_ADDENDUM.md`. All original signatures above remain valid; the items below are additive/clarifying. In case of conflict, the addendum and this section win.

### Glass rendering — Haze 1.1.1 live backdrop + AGSL rim
- Pins: `dev.chrisbanes.haze:haze:1.1.1` and `dev.chrisbanes.haze:haze-materials:1.1.1` (Compose 1.7.x compatible). Haze v1 has **no** `HazeStyle.effect` hook — do not try to inject AGSL through `HazeStyle`. Opt-ins: `@OptIn(ExperimentalHazeApi::class)` and, for materials, `@OptIn(ExperimentalHazeMaterialsApi::class)`.
- `ui/shaders/LiquidGlass.kt` exposes `LocalHazeState: ProvidableCompositionLocal<HazeState?> = staticCompositionLocalOf { null }` (package `com.ios27.appstore.ui.shaders`) and keeps the exact `liquidGlass(variant, cornerRadius, rimIntensity, enabled)` signature. When `LocalHazeState.current` is non-null, apply `Modifier.hazeChild(state, style)` with `HazeMaterials.regular()/ultraThin()` mapped from `GlassVariant`.
- Haze supplies **genuine live-backdrop blur**. The AGSL `RuntimeShader` is a rim-only overlay (specular rim + chromatic edge) above the haze background and below children so text stays crisp. No whole-glass `RenderEffect` blur.
- HONEST LIMITATION: AGSL here does **not** perform true pixel-level refraction/lensing of the backdrop. It is a stylized specular rim plus chromatic edge tint. Guard with `Build.VERSION.SDK_INT`, power-save check, and try/catch; fall back to a plain translucent scrim.

### Shared-element transitions
- `ui/components/SharedTransitionSupport.kt` provides `SharedKeys` (`storyHero`, `storyTitle`, `appIcon`, `appTitle`, `appGet`), `LocalSharedTransitionScope`, `LocalNavAnimatedVisibilityScope`, and helpers `Modifier.sharedHero(key)` / `Modifier.sharedAppElement(key)`.
- `SharedTransitionLayout` wraps the `NavHost`; each destination provides both scopes. Keys must match exactly between list components (`HeroCard`, `ChartRow`) and detail/article screens (`ArticleScreen`, `AppDetailScreen`). Keys only match within one `SharedTransitionScope`.

### Real metadata — no fabricated ratings
- GitHub: parse `sourceCode` for `https?://github.com/([^/]+)/([^/]+)`; call `GET /repos/{owner}/{repo}` (stargazers, forks) and `/releases` (published date, asset download counts) with documented headers. Cache with a daily-cache policy; respect the 60 req/hr unauthenticated limit; fail gracefully.
- F-Droid / IzzyOnDroid has **no ratings, download counts, or reviews**. Do not fabricate them: leave `rating=0f`, `hasRealRatings=false`, empty `ratingHistogram` / `reviews`. `RatingsSection` shows an honest "No user ratings available" state plus real GitHub stars / download count / release info. Never render illustrative histograms or reviews.

### Catalog refresh pipeline
- `StreamingFdroidParser`: Gson `JsonReader` over `ResponseBody.byteStream()`, parsing `apps`/`packages` incrementally and emitting batches (e.g. 100) to a callback; batch-upsert through a transactional DAO method.
- ETag: per-URL ETag stored in `SharedPreferences`; send `If-None-Match`; HTTP 304 is success-without-refresh.
- `CatalogSyncWorker` (`CoroutineWorker`, WorkManager `2.10.5`): unique one-time + periodic work, constraints connected + battery-not-low; enqueued from `AppApplication.kt`.

### Tab bar (EXACT)
- 3 capsule pills — **Today / Games / Apps** — plus **1 detached circular Search orb**. Active pill indicator, iOS HIG spacing, spring collapse (`Spring.DampingRatioNoBouncy` / `StiffnessMediumLow`), 0.96f press. No fourth in-capsule tab.

### Build bootstrap and CI
- The Gradle wrapper (`gradlew`, `gradle/wrapper/gradle-wrapper.jar`) may be absent. Bootstrap with W1's `scripts/bootstrap-gradle-wrapper.sh` (verified JAR URL `https://raw.githubusercontent.com/gradle/gradle/v8.9.0/gradle/wrapper/gradle-wrapper.jar`) or `gradle wrapper --gradle-version 8.9`. `build_module.sh` prefers `./gradlew`, falls back to system `gradle`, else prints actionable instructions.
- CI: `.github/workflows/build-ksu-module.yml` — triggers `push` / `pull_request` / `workflow_dispatch`; `ubuntu-latest`; `actions/checkout@v4`; `actions/setup-java@v4` (Temurin JDK 17); `android-actions/setup-android@v3`; installs `platforms;android-37` + matching build-tools with license acceptance and a clear error if the API 37 preview platform is unavailable; bootstraps the wrapper; runs `./gradlew assembleRelease`; stages the APK into `module/system/priv-app/iOS27AppStore/iOS27AppStore.apk`; zips `module/` contents into `iOS27AppStore-KSU.zip` (module.prop at zip root); uploads via `actions/upload-artifact@v4`.
- SDK 37 / JDK 17 prerequisites and the "based on documented iOS 26 Liquid Glass" disclaimer remain in force.
