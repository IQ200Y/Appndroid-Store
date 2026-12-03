"""Detection-only signature catalogue shared by the backend scanner.

Every marker here exists to REJECT a package. No routine in this project
produces, patches, or reconstructs an APK from these markers.
"""
import re

CHEAT_TAGS = [
    re.compile(r"unlimited\s*(money|coins|gems|diamonds|gold|cash)", re.I),
    re.compile(r"free\s*shopping", re.I),
    re.compile(r"god\s*mode", re.I),
    re.compile(r"speed\s*hack", re.I),
    re.compile(r"aimbot|wall\s*hack|wallhack", re.I),
    re.compile(r"mod\s*menu|mod\s*apk|hacked?\s*(game|version|apk)", re.I),
    re.compile(r"money\s*hack|gem\s*hack|cheat\s*(engine|menu|code)", re.I),
    re.compile(r"injector|inject(ed|ion)\s*(overlay|menu|lib)", re.I),
    re.compile(r"lucky\s*pather?|freedom\s*apk", re.I),
]

MOD_MENU_DEX = [
    "Lcom/mod/menu/", "Lme/happy/mod/", "Lmod/menu/", "Lcom/cheat/menu/",
    "Lorg/mod/", "Lcom/android/inject/", "Lcom/gameguardian/",
    "Lcom/lgl/", "Ltrainer/", "Lcom/cheatengine/",
]

INJECTOR_DEX = [
    "Lde/robv/android/xposed/", "Lfrida/", "Lcom/frida/", "Lgithub/frida/",
    "Lio/github/frida/", "Lcom/topjohnwu/magisk/", "Lorg/lsposed/",
    "Lcom/swift/sandhook/", "gameguardian", "libgg.so", "libfrida-gadget",
]

LICENSE_BYPASS_DEX = [
    "Lcom/android/vending/licensing/LicenseValidator;",
    "Lcom/android/vending/licensing/LicenseChecker;",
    "Lbilling/ac/", "Lorg/sufficientlysecure/", "licensechecker",
    "licensecheckresult", "LICENSE_STATUS_LICENSED",
]

INTRUSIVE_PERMISSIONS = {
    "android.permission.SYSTEM_ALERT_WINDOW",
    "android.permission.INJECT_EVENTS",
    "android.permission.PACKAGE_USAGE_STATS",
}

APK_SIG_MAGIC = b"APK Sig Block 42"


def cheat_tag_match(text: str):
    for pattern in CHEAT_TAGS:
        if pattern.search(text.replace("\n", " ")):
            return pattern.pattern
    return None
