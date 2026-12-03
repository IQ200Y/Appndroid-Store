#!/system/bin/sh
# ============================================================================
# service.sh — late-start service script (runs after boot completes).
# ----------------------------------------------------------------------------
# Safe, non-destructive post-boot hook. It only re-asserts a harmless read
# permission on the staged APK and is a placeholder for optional future hooks
# (e.g. signalling the companion app that the privileged module is active).
#
# Rules for this file:
#   * Never delete or rewrite files.
#   * Never change system partitions; operate only inside $MODDIR.
#   * All operations are best-effort and fail silently.
# ============================================================================

MODDIR=${0%/*}
APK="$MODDIR/system/priv-app/iOS27AppStore/iOS27AppStore.apk"

# Best-effort: ensure the staged APK stays world-readable. Harmless if already
# correct, and silently skipped if the file is absent (e.g. module disabled).
if [ -f "$APK" ]; then
  chmod 0644 "$APK" 2>/dev/null || true
fi

# Optional future hooks go here, guarded so they cannot break boot:
#   - setprop ios27appstore.module.active 1
#   - am broadcast -a com.ios27.appstore.MODULE_READY (only if app installed)
# None are enabled by default.

exit 0
