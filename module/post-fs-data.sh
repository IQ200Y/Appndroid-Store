#!/system/bin/sh
# ============================================================================
# post-fs-data.sh — early boot script (runs before zygote starts).
# ----------------------------------------------------------------------------
# Intentionally a non-destructive placeholder. This module needs no early
# mounts: the root manager's systemless overlay exposes the staged APK and the
# privapp-permissions XML automatically. Any future early-mount/overlay logic
# belongs here and MUST remain guarded and non-destructive.
#
# Rules for this file:
#   * Never delete, overwrite, or remount anything under /system or /data.
#   * Never loop indefinitely or block the boot process.
# ============================================================================

# MODDIR is the installed module directory (KernelSU/Magisk export the script
# path as $0). Kept for future use; no destructive action is taken.
MODDIR=${0%/*}

# Nothing to do at post-fs-data time. Exit cleanly and immediately.
exit 0
