package com.ios27.appstore.xposed

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodHook.MethodHookParam
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.Locale

/**
 * Xposed entry point (registered through `assets/xposed_init`).
 *
 * On Samsung One UI / shell / launcher processes, market and Play Store
 * package links are redirected to this app by rewriting the Intent's package
 * and component before chooser creation, activity start, or PackageManager
 * resolution. Every hook and every reflection lookup is guarded: a missing
 * class or a changed framework signature only logs a line and is otherwise
 * ignored, so the host app never crashes because of this module.
 */
class StoreLinkHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        val packageName = lpparam.packageName ?: return
        if (!isTarget(packageName)) return
        val classLoader = lpparam.classLoader ?: return

        hookIntentCreateChooser()
        hookActivityStartActivity(classLoader)
        hookContextImplStartActivity(classLoader)
        hookPackageManagerResolution(classLoader)

        XposedBridge.log("$TAG hooked $packageName")
    }

    private val redirectHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            val intent = param.args.firstOrNull() as? Intent ?: return
            if (isStoreLink(intent)) rewriteToStore(intent)
        }
    }

    /** Static `Intent.createChooser(Intent, CharSequence)`. */
    private fun hookIntentCreateChooser() {
        try {
            XposedHelpers.findAndHookMethod(
                Intent::class.java,
                "createChooser",
                Intent::class.java,
                CharSequence::class.java,
                redirectHook,
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG createChooser hook skipped: ${t.message}")
        }
    }

    /** `Activity.startActivity(Intent)` — framework class lives in the boot loader. */
    private fun hookActivityStartActivity(classLoader: ClassLoader) {
        try {
            val activityClass = XposedHelpers.findClass("android.app.Activity", classLoader)
            XposedHelpers.findAndHookMethod(
                activityClass,
                "startActivity",
                Intent::class.java,
                redirectHook,
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG Activity.startActivity hook skipped: ${t.message}")
        }
    }

    /** `ContextImpl.startActivity(Intent, Bundle)` covers non-Activity contexts. */
    private fun hookContextImplStartActivity(classLoader: ClassLoader) {
        try {
            XposedHelpers.findAndHookMethod(
                "android.app.ContextImpl",
                classLoader,
                "startActivity",
                Intent::class.java,
                Bundle::class.java,
                redirectHook,
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG ContextImpl.startActivity hook skipped: ${t.message}")
        }
    }

    /** PackageManager resolution for implicit store links. */
    private fun hookPackageManagerResolution(classLoader: ClassLoader) {
        val managerClass = try {
            XposedHelpers.findClass("android.app.ApplicationPackageManager", classLoader)
        } catch (t: Throwable) {
            XposedBridge.log("$TAG ApplicationPackageManager not found: ${t.message}")
            return
        }

        try {
            XposedHelpers.findAndHookMethod(
                managerClass,
                "queryIntentActivities",
                Intent::class.java,
                Int::class.javaPrimitiveType,
                redirectHook,
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG queryIntentActivities hook skipped: ${t.message}")
        }

        try {
            XposedHelpers.findAndHookMethod(
                managerClass,
                "resolveActivity",
                Intent::class.java,
                Int::class.javaPrimitiveType,
                redirectHook,
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG resolveActivity hook skipped: ${t.message}")
        }
    }

    private fun isStoreLink(intent: Intent): Boolean {
        if (intent.getPackage() == STORE_PACKAGE) return false
        if (intent.component?.packageName == STORE_PACKAGE) return false

        val data = intent.data ?: return false
        val scheme = data.scheme?.lowercase(Locale.ROOT)
        val host = data.host?.lowercase(Locale.ROOT)

        if (scheme == "market") return true
        if ((scheme == "https" || scheme == "http") && host == PLAY_HOST) return true

        val raw = data.toString()
        return raw.startsWith("market://", ignoreCase = true) ||
            raw.contains("$PLAY_HOST/store/apps/details", ignoreCase = true)
    }

    private fun rewriteToStore(intent: Intent) {
        try {
            intent.component = ComponentName.createRelative(STORE_PACKAGE, ".MainActivity")
            intent.setPackage(STORE_PACKAGE)
            // Shell / non-Activity contexts cannot start an activity without it.
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } catch (t: Throwable) {
            XposedBridge.log("$TAG failed to rewrite intent: ${t.message}")
        }
    }

    private fun isTarget(packageName: String): Boolean {
        if (packageName == STORE_PACKAGE || packageName.startsWith("$STORE_PACKAGE.")) return false
        return TARGET_PREFIXES.any { packageName.startsWith(it, ignoreCase = true) }
    }

    companion object {
        private const val TAG = "[iOS27Store]"
        private const val STORE_PACKAGE = "com.ios27.appstore"
        private const val PLAY_HOST = "play.google.com"

        private val TARGET_PREFIXES = arrayOf(
            "com.samsung.android",
            "com.sec.android",
            "com.android.shell",
            "com.android.launcher",
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.nexuslauncher",
            "com.android.systemui",
        )
    }
}
