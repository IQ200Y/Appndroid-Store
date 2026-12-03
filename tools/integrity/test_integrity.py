"""Self-contained tests using synthetic APK archives (no network required)."""
import json
import struct
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from apk_scanner import axml_strings, scan  # noqa: E402
from pipeline import Candidate, MirrorHealth, validate  # noqa: E402


def string_pool(strings):
    data = bytearray()
    offsets = []
    for s in strings:
        offsets.append(len(data))
        encoded = s.encode("utf-16-le")
        data += struct.pack("<H", len(s)) + encoded
        while len(data) % 4:
            data += b"\x00"
    header_size = 28
    strings_start = header_size + 4 * len(strings)
    size = strings_start + len(data)
    head = struct.pack(
        "<HHIIIIII", 0x0001, header_size, size, len(strings), 0, 0, strings_start, 0
    )
    # <HHI + 4 uints: stringCount, styleCount, flags, stringsStart, stylesStart
    head = struct.pack("<HHI", 0x0001, header_size, size)
    head += struct.pack("<IIIII", len(strings), 0, 0, strings_start, 0)
    return bytes(head) + b"".join(struct.pack("<I", o) for o in offsets) + bytes(data)


def make_apk(path, package, permissions=(), dex_markers=(), signed=True, version="1.2.3"):
    strings = [package, version, *permissions]
    with zipfile.ZipFile(path, "w") as zf:
        zf.writestr("AndroidManifest.xml", string_pool(strings))
        zf.writestr("classes.dex", b"\x00" * 32 + b"".join(m.encode() for m in dex_markers))
        if signed:
            zf.writestr("META-INF/CERT.RSA", b"signature-bytes")


class ScannerTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def candidate(self, **kw):
        defaults = dict(
            package_name="com.example.app",
            display_name="Example",
            version="1.2.3",
            source_platform="F-Droid",
            download_url="https://f-droid.org/repo/com.example.app_1.apk",
            tags=[],
        )
        defaults.update(kw)
        return Candidate(**defaults)

    def test_axml_string_pool_roundtrip(self):
        blob = string_pool(["com.example.app", "android.permission.SYSTEM_ALERT_WINDOW"])
        self.assertIn("com.example.app", axml_strings(blob))
        self.assertIn("android.permission.SYSTEM_ALERT_WINDOW", axml_strings(blob))

    def test_clean_package_passes(self):
        apk = self.dir / "clean.apk"
        make_apk(apk, "com.example.app", version="1.2.3")
        out = validate(self.candidate(), str(apk), "com.example.app")
        self.assertTrue(out["verified_clean"], out)
        self.assertEqual(out["release_type"], "OPEN_SOURCE")
        self.assertEqual(len(out["sha256"]), 64)
        json.dumps(out)

    def test_cheat_tag_rejected(self):
        apk = self.dir / "cheat.apk"
        make_apk(apk, "com.example.app")
        c = self.candidate(tags=["Unlimited Money and Gems"])
        out = validate(c, str(apk), "com.example.app")
        self.assertFalse(out["verified_clean"])
        self.assertEqual(out["rejection_reason"], "CHEAT_TAG")

    def test_overlay_permission_rejected(self):
        apk = self.dir / "overlay.apk"
        make_apk(apk, "com.example.app", permissions=["android.permission.SYSTEM_ALERT_WINDOW"])
        out = validate(self.candidate(), str(apk), "com.example.app")
        self.assertEqual(out["rejection_reason"], "OVERLAY_PERMISSION")

    def test_package_mismatch_rejected(self):
        apk = self.dir / "mismatch.apk"
        make_apk(apk, "com.other.app")
        out = validate(self.candidate(), str(apk), "com.example.app")
        self.assertEqual(out["rejection_reason"], "PACKAGE_MISMATCH")

    def test_missing_signature_rejected(self):
        apk = self.dir / "unsigned.apk"
        make_apk(apk, "com.example.app", signed=False)
        out = validate(self.candidate(), str(apk), "com.example.app")
        self.assertEqual(out["rejection_reason"], "MISSING_SIGNATURE")

    def test_mod_menu_dex_rejected(self):
        apk = self.dir / "mod.apk"
        make_apk(apk, "com.example.app", dex_markers=["Lcom/mod/menu/MainActivity;"])
        out = validate(self.candidate(), str(apk), "com.example.app")
        self.assertEqual(out["rejection_reason"], "MOD_MENU_DEX")

    def test_injector_dex_rejected(self):
        apk = self.dir / "inject.apk"
        make_apk(apk, "com.example.app", dex_markers=["Lde/robv/android/xposed/XposedHelpers;"])
        out = validate(self.candidate(), str(apk), "com.example.app")
        self.assertEqual(out["rejection_reason"], "INJECTOR_DEX")

    def test_license_bypass_dex_rejected(self):
        apk = self.dir / "lvl.apk"
        make_apk(apk, "com.example.app", dex_markers=["Lcom/android/vending/licensing/LicenseChecker;"])
        out = validate(self.candidate(), str(apk), "com.example.app")
        self.assertEqual(out["rejection_reason"], "LICENSE_BYPASS_DEX")

    def test_split_flag(self):
        apk = self.dir / "split.apk"
        make_apk(apk, "com.example.app")
        c = self.candidate(split_urls=["https://x/split_arm64.apk"])
        out = validate(c, str(apk), "com.example.app")
        self.assertTrue(out["has_split_apks"])


class HealthTests(unittest.TestCase):
    def test_dead_mirror_skipped(self):
        h = MirrorHealth()
        url = "https://dead.example/x.apk"
        for _ in range(h.MAX_FAILURES):
            h.fail(url)
        self.assertFalse(h.healthy(url))
        self.assertTrue(h.healthy("https://alive.example/y.apk"))

    def test_cloudflare_block_skipped(self):
        h = MirrorHealth()
        url = "https://cf.example/x.apk"
        h.fail(url, cloudflare=True)
        self.assertFalse(h.healthy(url))


if __name__ == "__main__":
    unittest.main(verbosity=2)
