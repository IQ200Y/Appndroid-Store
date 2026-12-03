#!/system/bin/sh
# ============================================================================
# customize.sh — KernelSU / Magisk installer for the iOS 27 App Store module
# ----------------------------------------------------------------------------
# Executed by the root manager while the module is being installed, with
# $MODPATH pointing at the staged (systemless) module directory.
#
# Responsibilities:
#   * Verify a compatible Android API level (minSdk 26 / Android 8.0).
#   * Create system/priv-app/iOS27AppStore/.
#   * Place iOS27AppStore.apk into that directory (module zip root or
#     pre-staged path are both supported).
#   * Apply correct file (0644) and directory (0755) permissions via
#     set_perm_recursive / set_perm, with safe fallbacks.
#   * Never write directly to /system or /data — this is a systemless module.
# ============================================================================

# --- Environment / compatibility -------------------------------------------
# Magisk and KernelSU export these. Fallbacks keep this script safe to source
# from a plain shell (e.g. static inspection) without breaking anything.
MODPATH=${MODPATH:-/data/adb/modules/ios27appstore}
API=${API:-$(getprop ro.build.version.sdk 2>/dev/null)}
API=${API:-0}
IS64BIT=${IS64BIT:-false}

# ui_print is supplied by the installer. Provide a no-op-safe fallback.
if ! command -v ui_print >/dev/null 2>&1; then
  ui_print() { echo "$1"; }
fi

# Fallback implementations ONLY when the root manager did not provide them.
# They intentionally ignore owner/group on non-root shells and fail softly.
if ! command -v set_perm >/dev/null 2>&1; then
  set_perm() {
    # set_perm <path> <owner> <group> <mode>
    [ -e "$1" ] || return 0
    chmod "${4:-0644}" "$1" 2>/dev/null || true
  }
fi

if ! command -v set_perm_recursive >/dev/null 2>&1; then
  set_perm_recursive() {
    # set_perm_recursive <path> <owner> <group> <dir_mode> <file_mode>
    _spr_path=$1
    _spr_dmode=${4:-0755}
    _spr_fmode=${5:-0644}
    [ -d "$_spr_path" ] || return 0
    find "$_spr_path" -type d -exec chmod "$_spr_dmode" {} \; 2>/dev/null || true
    find "$_spr_path" -type f -exec chmod "$_spr_fmode" {} \; 2>/dev/null || true
  }
fi

ui_print "********************************************"
ui_print "  iOS 27 App Store — KernelSU module"
ui_print "  API: $API    64-bit: $IS64BIT"
ui_print "********************************************"

# Enforce the locked minSdk (26). API=0 means "unknown" — allow with a warning.
case "$API" in
  ''|*[!0-9]*) API=0 ;;
esac
if [ "$API" -gt 0 ] && [ "$API" -lt 26 ]; then
  ui_print "! Android 8.0 (API 26) or newer is required."
  ui_print "! Detected API level: $API"
  if command -v abort >/dev/null 2>&1; then
    abort "Unsupported Android version; install aborted."
  else
    exit 1
  fi
fi

# --- Prepare the privileged app directory ----------------------------------
TARGET_DIR="$MODPATH/system/priv-app/iOS27AppStore"
APK_NAME="iOS27AppStore.apk"

ui_print "- Creating system/priv-app/iOS27AppStore"
mkdir -p "$TARGET_DIR"

# build_module.sh stages the APK directly into the priv-app path. For extra
# robustness also accept an APK dropped at the module zip root and move it in.
if [ -f "$MODPATH/$APK_NAME" ]; then
  ui_print "- Moving $APK_NAME from module root into priv-app"
  mv -f "$MODPATH/$APK_NAME" "$TARGET_DIR/$APK_NAME"
fi

if [ ! -f "$TARGET_DIR/$APK_NAME" ]; then
  ui_print "! ERROR: $APK_NAME was not found in the module."
  ui_print "! The module zip must contain $APK_NAME."
  if command -v abort >/dev/null 2>&1; then
    abort "Missing APK; install aborted."
  else
    exit 1
  fi
fi

ui_print "- Staged APK: system/priv-app/iOS27AppStore/$APK_NAME"

# --- Permissions ------------------------------------------------------------
# Whole module: directories 0755, files 0644. Then explicitly re-assert the
# APK permissions so the privileged app is world-readable by the system.
ui_print "- Applying permissions (dirs 0755 / files 0644)"
set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$TARGET_DIR" 0 0 0755
set_perm "$TARGET_DIR/$APK_NAME" 0 0 0644

ui_print "- iOS 27 App Store module installed successfully."
ui_print "- Reboot, then enable the module in KernelSU if prompted."

exit 0
