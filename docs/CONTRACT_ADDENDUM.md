# CONTRACT ADDENDUM v2 — limitation remediation (auto mode)

This addendum extends `CONTRACT.md`. All original signatures stay valid; everything below is ADDITIVE or an explicitly approved internal change. Ownership is unchanged except where noted.

## Verified library pins (research-backed)
- Haze: `dev.chrisbanes.haze:haze:1.1.1` + `dev.chrisbanes.haze:haze-materials:1.1.1` (Compose 1.7.x-compatible). Haze v1 has NO `HazeStyle.effect` hook → do NOT try to inject AGSL into `HazeStyle`. `@OptIn(ExperimentalHazeApi::class)`, materials may need `@OptIn(ExperimentalHazeMaterialsApi::class)`.
- WorkManager: `androidx.work:work-runtime-ktx:2.10.5` (Kotlin 2.0.21-safe).
- Shared transitions: `androidx.compose.animation:animation` (BOM-managed), `@OptIn(ExperimentalSharedTransitionApi::class)`.
- Gradle wrapper JAR bootstrap URL (verified 200): `https://raw.githubusercontent.com/gradle/gradle/v8.9.0/gradle/wrapper/gradle-wrapper.jar`.
- `TextStyle.fontFeatureSettings = "tnum"` IS public in Compose 1.0+; no opt-in.

## W1 — build-config (adds deps + wrapper infra)
Add to `app/build.gradle.kts`: Haze 1.1.1 (haze + haze-materials), WorkManager 2.10.5, explicit `androidx.compose.animation:animation`. Add root-level `gradlew`, `gradlew.bat`, and `scripts/bootstrap-gradle-wrapper.sh` (downloads the verified JAR if missing; otherwise `gradle wrapper --gradle-version 8.9`). Keep `gradle/wrapper/gradle-wrapper.properties` distributionUrl = gradle-8.9-bin.zip.

## W4 — shader/theme (Haze integration + tnum)
In `ui/shaders/LiquidGlass.kt` (KEEP the exact `liquidGlass(variant, cornerRadius, rimIntensity, enabled)` signature):
- Expose `val LocalHazeState: ProvidableCompositionLocal<HazeState?> = staticCompositionLocalOf { null }` (package `com.ios27.appstore.ui.shaders`).
- Read `LocalHazeState.current`. When non-null, apply `Modifier.hazeChild(state, style)` using `HazeMaterials.regular()/ultraThin()` mapped from `GlassVariant`, guarded with `@OptIn(ExperimentalHazeApi::class)`. When null or on unsupported API/power-save, keep the existing scrim fallback.
- Keep the AGSL specular-rim + chromatic-edge shader, but apply it to a dedicated rim-only overlay drawn ABOVE the haze background and BELOW children so text stays crisp — do NOT apply a blur RenderEffect to the whole glass (that was the old self-frosting bug).
- Document honestly: Haze provides genuine live-backdrop blur; the AGSL layer provides specular rim + chromatic edge tint (not a true pixel-level refraction of backdrop through a lens).
- In `ui/theme/Type.kt`: remove the false comment; set `fontFeatureSettings = "tnum"` on the numeric/tabular style.

## W5 — components (shared-transition support + real ratings + tab parity)
Add `ui/components/SharedTransitionSupport.kt` (package `com.ios27.appstore.ui.components`):
```kotlin
object SharedKeys {
  fun storyHero(id: String) = "story-hero-$id"
  fun storyTitle(id: String) = "story-title-$id"
  fun appIcon(pkg: String) = "app-icon-$pkg"
  fun appTitle(pkg: String) = "app-title-$pkg"
  fun appGet(pkg: String) = "app-get-$pkg"
}
val LocalSharedTransitionScope: ProvidableCompositionLocal<SharedTransitionScope?> = staticCompositionLocalOf { null }
val LocalNavAnimatedVisibilityScope: ProvidableCompositionLocal<AnimatedVisibilityScope?> = staticCompositionLocalOf { null }
@Composable fun Modifier.sharedHero(key: String): Modifier      // sharedBounds on scopes present
@Composable fun Modifier.sharedAppElement(key: String): Modifier // sharedElement on scopes present
```
- Apply these in `HeroCard` (storyHero + storyTitle), `ChartRow` (appIcon/appTitle/appGet around each ranked item), and any other list rows that navigate to AppDetail. Keys must match W6's detail/article usage exactly.
- `RatingsSection`: use the NEW real AppInfo fields (see W2). If `hasRealRatings` is false, show an honest "No user ratings available" state PLUS GitHub stars / download count / release info; NEVER generate illustrative histogram/reviews.
- Tab bar parity: strict 3 capsule pills + detached circular Search orb, active pill indicator, iOS HIG spacing, spring collapse (Spring.DampingRatioNoBouncy / StiffnessMediumLow), 0.96f press.

## W6 — screens (shared elements on detail/article + tnum)
- `ArticleScreen`: apply `Modifier.sharedHero(SharedKeys.storyHero(story.id))` to hero image and `sharedBounds` equivalent via the helper for the title, matching W5's HeroCard keys.
- `AppDetailScreen`: apply `sharedAppElement(SharedKeys.appIcon(packageName))` to the 118dp icon, title to `appTitle(pkg)`, GetButton wrapper to `appGet(pkg)`. Wrap with the helpers from W5 — do NOT change component signatures.
- Replace inline `fontFeatureSettings = "tnum"` copies with `AppTheme.typography.tabularFigures` (the W4 style that sets the feature).

## W7 — app entry (Haze root + shared scopes + work enqueue)
- In `AppNavigation.kt`: obtain `val hazeState = rememberHazeState()`; wrap root content with `CompositionLocalProvider(LocalHazeState provides hazeState)` and apply `Modifier.haze(hazeState)` to the scrolling/backdrop container (opt-in ExperimentalHazeApi). Glass children then pick it up automatically via W4's LocalHazeState.
- Wrap NavHost in `SharedTransitionLayout`; in EACH `composable {}` entry, provide:
  `LocalSharedTransitionScope provides this@SharedTransitionLayout` and
  `LocalNavAnimatedVisibilityScope provides this@composable`.
  Use `AnimatedContent` for tab-screen switching / article story content where it helps. Keys only match inside one SharedTransitionScope.
- In `AppApplication.kt`: enqueue unique one-time + periodic `CatalogSyncWorker` (constraints: connected, battery not low).

## W2 — data (streaming + ETag + Worker + real metadata)
- Add to `AppInfo` (defaults keep compatibility): `githubStars: Long = 0`, `githubForks: Long = 0`, `downloadCount: Long = 0`, `hasRealRatings: Boolean = false`, `ratingHistogram: List<Int> = emptyList()` (5→1), `reviews: List<AppReview> = emptyList()`, `metadataSource: String = ""`. Add `data class AppReview(val author: String, val rating: Float, val body: String, val date: String, val source: String)`.
- `data/remote/StreamingFdroidParser.kt`: Gson `JsonReader` over `ResponseBody.byteStream()`, parse `apps`/`packages` incrementally, emit batches (e.g., 100) to a callback; batch-upsert via a new `@Transaction` DAO method. Replace full-tree Retrofit parsing for the primary F-Droid/Izzy source.
- ETag: store per-URL ETag in SharedPreferences, send `If-None-Match`, treat HTTP 304 as success-without-refresh.
- `data/sync/CatalogSyncWorker.kt`: `CoroutineWorker` performing the streaming refresh + metadata enrichment; returns success/failure/retry.
- Real metadata: parse `sourceCode` for `https?://github.com/([^/]+)/([^/]+)`; call GitHub `GET /repos/{owner}/{repo}` (stargazers_count, forks_count) and `/releases` (published_at, asset download_count) with the documented headers; cache in Room (new metadata entity/DAO or columns). F-Droid has NO download counts/ratings — do NOT fabricate. If no real ratings exist, leave `rating=0f`, `hasRealRatings=false`, empty histogram/reviews. Handle 60 req/hr unauthenticated limit with a daily-cache policy and graceful failure.

## W8 — packaging/docs (CI + docs sync)
- Add `.github/workflows/build-ksu-module.yml`: JDK 17, `android-actions/setup-android@v3`, install `platforms;android-37` + build-tools, generate wrapper (`gradle wrapper --gradle-version 8.9`), `./gradlew assembleRelease`, run `build_module.sh`-equivalent packaging, upload `iOS27AppStore-KSU.zip` as artifact.
- Update `README.md` and `docs/CONTRACT.md`: document Haze real-backdrop blur, shared transitions, real metadata source behavior, streaming/ETag/Worker refresh, and EXACT tab bar layout = 3 pills (Today/Games/Apps) + 1 detached Search orb.

## Final audit (coordinator-spawned reviewer, after all workers)
Cross-file import/signature/version/Compose-API audit over every `.kt` and `.gradle.kts`; report READY_FOR_BUILD or concrete fixes.
