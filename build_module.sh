#!/usr/bin/env bash
# ============================================================================
# build_module.sh — build the app, stage the APK into the module, and package
#                   a flashable KernelSU/Magisk module zip.
# ----------------------------------------------------------------------------
# Produces: iOS27AppStore-KSU.zip  (at the repository root)
#
# Zip layout (module.prop sits at the zip root, as root managers require):
#   iOS27AppStore-KSU.zip
#   ├── module.prop
#   ├── customize.sh
#   ├── post-fs-data.sh
#   ├── service.sh
#   └── system/
#       ├── etc/permissions/privapp-permissions-ios27appstore.xml
#       └── priv-app/iOS27AppStore/
#           ├── iOS27AppStore.apk   <-- injected by this script
#           └── .gitkeep
#
# The script is idempotent: re-running it rebuilds and overwrites the zip.
# ============================================================================
set -euo pipefail

# Resolve the repository root from this script's own location so the script
# works regardless of the caller's current working directory.
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR"

MODULE_DIR="$ROOT_DIR/module"
APK_DEST="$MODULE_DIR/system/priv-app/iOS27AppStore/iOS27AppStore.apk"
ZIP_OUT="$ROOT_DIR/iOS27AppStore-KSU.zip"

echo "==> [1/5] Building release APK (:app:assembleRelease)"

# The Gradle wrapper launcher (gradlew + gradle-wrapper.jar) is not shipped in
# this checkout. Prefer ./gradlew when fully present, fall back to a system
# `gradle`, and otherwise emit an actionable error instead of failing crypticly.
GRADLE_CMD=""
if [ -f ./gradlew ]; then
  chmod +x ./gradlew 2>/dev/null || true
  if [ -x ./gradlew ]; then
    if [ -f gradle/wrapper/gradle-wrapper.jar ]; then
      GRADLE_CMD="./gradlew"
    else
      echo "    WARNING: gradlew found but gradle/wrapper/gradle-wrapper.jar is missing."
      echo "             Trying a system gradle instead (see error hint if none is found)."
    fi
  fi
fi
if [ -z "$GRADLE_CMD" ] && command -v gradle >/dev/null 2>&1; then
  GRADLE_CMD="$(command -v gradle)"
fi
if [ -z "$GRADLE_CMD" ]; then
  cat >&2 <<'EOF'
ERROR: No usable Gradle launcher was found.

  Neither an executable ./gradlew (with gradle/wrapper/gradle-wrapper.jar)
  nor a system `gradle` on PATH is available in this checkout.

  Fix this before building, then re-run ./build_module.sh:

    1. Generate the Gradle wrapper from the repository root:
         gradle wrapper --gradle-version 8.9
       (creates gradlew, gradlew.bat and gradle/wrapper/gradle-wrapper.jar)
       -- OR --
    2. Generate it from Android Studio:
         File > Project Structure > Gradle > use "Gradle wrapper", then sync.
       -- OR --
    3. Install Gradle 8.9 and put `gradle` on your PATH (the script will use it
       automatically as a fallback).

  Then re-run: ./build_module.sh
EOF
  exit 1
fi
echo "    Using Gradle launcher: $GRADLE_CMD"
"$GRADLE_CMD" :app:assembleRelease --no-daemon

echo "==> [2/5] Locating the release APK"
RELEASE_DIR="app/build/outputs/apk/release"
APK_SRC=""
# Prefer a signed release build when present, then the unsigned variant.
for candidate in \
  "$RELEASE_DIR/app-release.apk" \
  "$RELEASE_DIR/app-release-unsigned.apk"; do
  if [ -f "$candidate" ]; then
    APK_SRC="$candidate"
    break
  fi
done
# Last resort: any APK produced in the release output directory.
if [ -z "$APK_SRC" ] && [ -d "$RELEASE_DIR" ]; then
  APK_SRC="$(find "$RELEASE_DIR" -maxdepth 1 -type f -name '*.apk' 2>/dev/null | head -n 1 || true)"
fi
if [ -z "$APK_SRC" ]; then
  echo "ERROR: No release APK found under $RELEASE_DIR" >&2
  exit 1
fi
echo "    Found: $APK_SRC"

echo "==> [3/5] Staging the APK into the module"
mkdir -p "$(dirname "$APK_DEST")"
cp -f "$APK_SRC" "$APK_DEST"
chmod 0644 "$APK_DEST"
echo "    Staged: $APK_DEST"

echo "==> [4/5] Packaging the module zip: $ZIP_OUT"
# Ensure root-manager scripts carry executable bits in the zip (POSIX hosts).
chmod 0755 \
  "$MODULE_DIR/customize.sh" \
  "$MODULE_DIR/post-fs-data.sh" \
  "$MODULE_DIR/service.sh" 2>/dev/null || true
rm -f "$ZIP_OUT"
(
  cd "$MODULE_DIR"
  if command -v zip >/dev/null 2>&1; then
    # Entries are stored relative to the module dir => module.prop at zip root.
    zip -r -q "$ZIP_OUT" .
  elif command -v python3 >/dev/null 2>&1; then
    # Portable fallback (e.g. environments without the `zip` binary).
    python3 - "$ZIP_OUT" <<'PY'
import os
import sys
import zipfile

out = sys.argv[1]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zf:
    for root, _dirs, files in os.walk("."):
        for name in files:
            path = os.path.join(root, name)
            rel = os.path.relpath(path, ".").replace(os.sep, "/")
            zf.write(path, rel)
PY
  else
    echo "ERROR: neither 'zip' nor 'python3' is available to create the zip." >&2
    exit 1
  fi
)
if [ ! -f "$ZIP_OUT" ]; then
  echo "ERROR: Failed to create $ZIP_OUT" >&2
  exit 1
fi
echo "    Created: $ZIP_OUT ($(du -h "$ZIP_OUT" 2>/dev/null | cut -f1 || echo '?'))"

echo "==> [5/5] Done. Next steps:"
echo "    1. Copy $ZIP_OUT to your device."
echo "    2. KernelSU Manager -> Modules -> Install from storage -> select the zip."
echo "    3. Reboot. Verify: su -c 'ls -l /system/priv-app/iOS27AppStore'"
echo "    4. (Optional) In LSPosed, enable the iOS 27 App Store module if you want"
echo "       the StoreLinkHook to rewrite market:// links, then force-stop the app."
echo "    5. Open the app; catalog data comes from IzzyOnDroid / F-Droid."
echo
echo "NOTE: This module is systemless. It does not modify /system directly."
echo "NOTE: Build verification requires a local Android SDK and JDK 17."
