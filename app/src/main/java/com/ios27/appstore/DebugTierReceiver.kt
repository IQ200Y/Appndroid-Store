package com.ios27.appstore

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.util.Log
import com.ios27.appstore.data.repository.ApkDownloadRepository

/**
 * Debug-only tier selector so install fallbacks can be exercised end-to-end
 * from a shell: `adb shell am broadcast -a com.ios27.appstore.force.tier --es tier apkpure`.
 * In release builds BuildConfig.DEBUG is false and the receiver is a no-op.
 */
class DebugTierReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Only debuggable builds honour the hook; release installs are unaffected.
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val tier = intent.getStringExtra("tier")
        ApkDownloadRepository.debugForceTier = tier?.takeIf { it in VALID }
        Log.d("ApkDownload", "debugForceTier=${ApkDownloadRepository.debugForceTier}")
    }

    private companion object {
        val VALID = setOf("apkpure", "apkpure_xapk", "mirror")
    }
}
