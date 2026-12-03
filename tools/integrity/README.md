# Package Integrity & Anti-Tamper Validation Pipeline

This module implements the third-party mirror resolution and the **defensive**
validation half of the package-ingestion spec.

## Scope decision

Implemented:
- Unified `PackageSourceProvider` interface with health-monitored adapters:
  - `LiteApksResolver` (search -> detail -> direct CDN, redirect following)
  - `HappyModResolver` (JSON search API, version-specific clean package)
  - `MobilismResolver` (forum search -> topic -> attachment)
  - `MirrorFallback` (APKMirror, then Aptoide)
  - F-Droid and direct URL providers
- `MirrorHealthMonitor` / `MirrorHealth`: auto-skip dead, slow and
  Cloudflare-blocked mirrors (403/503 and challenge bodies mark a host unhealthy).
- `FreeAppPolicy` (Play `price` + `isFree`, fail-closed) and `VariantPolicy`
  (UNTOUCHED releases only). A paid app never reaches a mirror; "premium/pro
  unlocked", "no ads", "mod", "unlimited money", "aimbot", etc. are rejected.
- Anti-cheat tag filter + static analysis: SHA-256, binary-manifest package /
  version / overlay-permission checks, v1/v2 signature presence, streaming DEX
  scan for mod-menu, injector and licence-bypass classes.
- Split ABI/DPI APK + OBB unified container layout and normalized JSON output.
- `source_platform` values: `LiteAPKs`, `HappyMod`, `Mirror`, `F-Droid`,
  `Aptoide`, `Google Play`.

Not implemented, by design: paid-to-free resolution, LVL/licence bypass, and
`PRO_UNLOCKED` / `AD_REMOVED` release types. Obtaining licence-unlocked builds
of paid apps and redistributing modified third-party binaries is software
piracy, not integrity engineering; a truthful `verified_clean: true` cannot be
attached to such a binary. The DEX scanner therefore *rejects* licence-bypass
markers rather than producing them, and `release_type` is limited to honest,
attestable values: `UNTOUCHED_OFFICIAL`, `OPEN_SOURCE`, `FREE_PUBLIC`.

## Files

| File | Role |
|------|------|
| `app/.../integrity/IntegrityModels.kt` | Candidate, classifications, normalized schema |
| `app/.../integrity/AcquisitionPolicy.kt` | FreeAppPolicy + VariantPolicy |
| `app/.../integrity/PackageSourceProvider.kt` | Interface, health monitor, F-Droid/Aptoide |
| `app/.../integrity/MirrorSourceProviders.kt` | Four named mirror resolvers + engine |
| `app/.../integrity/ApkIntegrityGate.kt` | On-device static analysis gate |
| `app/.../integrity/SplitBundleAssembler.kt` | Split/OBB unified container |
| `signatures.py` | Shared detection markers (rejection-only) |
| `apk_scanner.py` | SHA-256, AXML parsing, signature & DEX scan |
| `pipeline.py` | Source fan-out + validation + normalized output |
| `mirror_providers.py` | Python mirror adapters, free/variant policy, engine |
| `test_integrity.py` / `test_mirror_providers.py` | 21 self-contained tests |
| `demo_output.py` | Prints normalized JSON (clean / rejected / mirror) |

## Run tests

```
python test_integrity.py
python test_mirror_providers.py
python demo_output.py
```
