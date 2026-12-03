"""Fixture-based tests for the mirror adapters (no live network)."""
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from mirror_providers import (  # noqa: E402
    HappyModResolver, LiteApksResolver, MirrorEngine, MirrorFallback,
    StaticFreePolicy, VariantPolicy,
)
from pipeline import MirrorHealth  # noqa: E402

SEARCH = """
<html><body>
<a href="https://liteapks.com/music-2.html">Music</a>
<a href="https://liteapks.com/spotify-lite.html">Spotify Lite</a>
</body></html>
"""

DETAIL = """
<html><body><h1>Spotify Music</h1>
<span>Version: 9.0.40.123</span>
<a href="https://cdn.example.com/Spotify_9.0.40.123.apk">Download APK</a>
</body></html>
"""

CF = "<html>Just a moment... cf-chl_opt challenge</html>"


class VariantPolicyTests(unittest.TestCase):
    def test_untouched_allowed(self):
        ok, _ = VariantPolicy.evaluate("Spotify Music", ["Music", "Audio"])
        self.assertTrue(ok)

    def test_mod_claims_rejected(self):
        for title in (
            "Spotify MOD Unlimited Money",
            "Spotify Premium Unlocked",
            "Spotify Pro Version Free",
            "Spotify No Ads",
            "Spotify VIP Unlocked",
        ):
            with self.subTest(title=title):
                ok, reason = VariantPolicy.evaluate(title, [])
                self.assertFalse(ok, title)
                self.assertTrue(reason)

    def test_cheat_tag_rejected(self):
        ok, reason = VariantPolicy.evaluate("Something", ["Aimbot", "God Mode"])
        self.assertFalse(ok)
        self.assertIn("cheat tag", reason)


class LiteApksTests(unittest.TestCase):
    def make_resolver(self, pages):
        health = MirrorHealth()
        resolver = LiteApksResolver(health)
        resolver.fetch = lambda url: pages.get(url)
        return resolver, health

    def test_search_detail_and_apk_link(self):
        pages = {
            "https://liteapks.com/?s=com.spotify.music": SEARCH,
            "https://liteapks.com/?s=music": SEARCH,
            "https://liteapks.com/music-2.html": DETAIL,
        }
        resolver, _ = self.make_resolver(pages)
        c = resolver.resolve("com.spotify.music")
        self.assertIsNotNone(c)
        self.assertEqual(c.source_platform, "LiteAPKs")
        self.assertEqual(c.version, "9.0.40.123")
        self.assertIn("Spotify_9.0.40.123.apk", c.download_url)

    def test_cloudflare_page_skipped(self):
        pages = {
            "https://liteapks.com/?s=com.spotify.music": CF,
            "https://liteapks.com/?s=music": CF,
        }
        resolver, health = self.make_resolver(pages)
        self.assertIsNone(resolver.resolve("com.spotify.music"))
        self.assertFalse(health.healthy("https://liteapks.com/?s=com.spotify.music"))


class HappyModTests(unittest.TestCase):
    def test_clean_json_candidate(self):
        health = MirrorHealth()
        resolver = HappyModResolver(health)
        body = json.dumps({"data": {"list": [{
            "package_name": "com.spotify.music", "name": "Spotify Music",
            "version": "9.0.40", "tags": ["music"],
            "download_url": "https://cdn.example.com/spotify.apk",
        }]}})
        resolver.fetch = lambda url: body
        c = resolver.resolve("com.spotify.music")
        self.assertIsNotNone(c)
        self.assertEqual(c.source_platform, "HappyMod")

    def test_mod_variant_rejected(self):
        resolver = HappyModResolver(MirrorHealth())
        body = json.dumps({"data": {"list": [{
            "package_name": "com.spotify.music", "name": "Spotify Unlimited Money MOD",
            "version": "9.0.40", "tags": [],
            "download_url": "https://cdn.example.com/spotify.apk",
        }]}})
        resolver.fetch = lambda url: body
        self.assertIsNone(resolver.resolve("com.spotify.music"))


class EngineTests(unittest.TestCase):
    def test_paid_app_never_reaches_mirrors(self):
        engine = MirrorEngine(StaticFreePolicy({"com.spotify.music"}))
        for resolver in engine.resolvers:
            resolver.resolve = lambda pkg: self.fail("paid app reached a mirror")  # noqa: ARG005
        self.assertIsNone(engine.resolve("com.paid.premium"))

    def test_free_untouched_is_resolved(self):
        engine = MirrorEngine(StaticFreePolicy({"com.spotify.music"}))
        engine.resolvers = []
        from pipeline import Candidate
        engine.resolvers = [type("R", (), {
            "resolve": lambda self, pkg: Candidate(pkg, "Spotify Music", "9.0", "Mirror",
                                                   "https://cdn.example.com/a.apk", []),
            "platform": "Mirror",
        })()]
        c = engine.resolve("com.spotify.music")
        self.assertIsNotNone(c)
        self.assertEqual(c.source_platform, "Mirror")


if __name__ == "__main__":
    unittest.main(verbosity=2)
