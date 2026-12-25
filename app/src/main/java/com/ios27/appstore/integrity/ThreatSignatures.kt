package com.ios27.appstore.integrity

/**
 * Detection-only signature catalogue.
 *
 * EVERYTHING here exists to REJECT a package. The on-device gate and the
 * backend scanner share the same marker lists so a binary that is refused on
 * the server is also refused locally. Markers are deliberately specific to
 * tampering/injection artefacts and cheat advertising — an ordinary app that
 * happens to use, say, an ad SDK will not trip these.
 */
object ThreatSignatures {

    /** Listing tags / titles / descriptions that advertise a cheat or a mod. */
    val CHEAT_TAGS: List<Regex> = listOf(
        Regex("unlimited\\s*(money|coins|gems|diamonds|gold|cash)", RegexOption.IGNORE_CASE),
        Regex("free\\s*shopping", RegexOption.IGNORE_CASE),
        Regex("god\\s*mode", RegexOption.IGNORE_CASE),
        Regex("speed\\s*hack", RegexOption.IGNORE_CASE),
        Regex("aimbot|wall\\s*hack|wallhack", RegexOption.IGNORE_CASE),
        Regex("mod\\s*menu|mod\\s*apk|hacked?\\s*(game|version|apk)", RegexOption.IGNORE_CASE),
        Regex("money\\s*hack|gem\\s*hack|cheat\\s*(engine|menu|code)", RegexOption.IGNORE_CASE),
        Regex("injector|inject(ed|ion)\\s*(overlay|menu|lib)", RegexOption.IGNORE_CASE),
        Regex("lucky\\s*patcher?|freedom\\s*apk", RegexOption.IGNORE_CASE)
    )

    /** DEX class/method markers for injected floating menus and trainers. */
    val MOD_MENU_DEX: List<String> = listOf(
        "Lcom/mod/menu/", "Lme/happy/mod/", "Lmod/menu/", "Lcom/cheat/menu/",
        "Lorg/mod/", "Lcom/android/inject/", "Lcom/gameguardian/",
        "Lcom/lgl/", "Ltrainer/", "Lcom/cheatengine/"
    )

    /** DEX markers for hooking/injection runtimes (Frida, Xposed, GG). */
    val INJECTOR_DEX: List<String> = listOf(
        "Lde/robv/android/xposed/", "Lfrida/", "Lcom/frida/",
        "Lgithub/frida/", "Lio/github/frida/", "Lde/robv/android/xposed/XposedHelpers;",
        "Lcom/topjohnwu/magisk/", "Lorg/lsposed/", "Lcom/swift/sandhook/",
        "gameguardian", "libgg.so", "libfrida-gadget"
    )

    /** DEX markers for known license/billing patchers (never present in clean Google Play LVL builds). */
    val LICENSE_BYPASS_DEX: List<String> = listOf(
        "Lcom/chelpus/",
        "Lcom/dimonvideo/luckypatcher/",
        "Lcom/forpda/lp/",
        "Lcom/android/vending/billing/InAppBillingService/LACK/",
        "Lcom/android/vending/billing/InAppBillingService/LOCK/",
        "Lbilling/ac/",
        "Lkotlin/jvm/internal/Intrinsics;LICENCE"
    )

    /** Android permissions whose presence is a strong injection/tamper signal. */
    val INTRUSIVE_PERMISSIONS: Set<String> = setOf(
        "android.permission.SYSTEM_ALERT_WINDOW",
        "android.permission.INJECT_EVENTS",
        "android.permission.PACKAGE_USAGE_STATS"
    )

    fun cheatTagMatch(text: String): String? {
        val joined = text.replace('\n', ' ')
        return CHEAT_TAGS.firstOrNull { it.containsMatchIn(joined) }?.pattern
    }
}
