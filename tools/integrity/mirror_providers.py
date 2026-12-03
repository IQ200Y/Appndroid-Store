"""Third-party mirror resolvers — free, unmodified releases only.

Every resolver is gated twice:
  * FreeAppPolicy: the package must be FREE on Google Play (fail-closed).
  * VariantPolicy: the published variant must be UNTOUCHED (no unlocked/pro/
    mod/cheat claims).
Results are still passed through pipeline.validate() (static analysis) before
any verified_clean attestation is produced.

No resolver here requests a licence-unlocked build or a "PRO_UNLOCKED" /
"AD_REMOVED" artefact. LiteAPKs, HappyMod and Mobilism are primarily mod/piracy
mirrors; they are used only to locate a free, unmodified APK whose integrity can
then be independently verified.
"""
from __future__ import annotations

import json
import re
import time
import urllib.error
import urllib.parse
import urllib.request
from abc import ABC, abstractmethod
from typing import Optional

from pipeline import Candidate, MirrorHealth, SourceProvider
import signatures

CHROME_UA = (
    "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36"
)

MODIFIED_CLAIMS = [
    re.compile(r"premium\s*(unlocked|cracked|free)", re.I),
    re.compile(r"pro\s*(unlocked|version|cracked|free)", re.I),
    re.compile(r"(unlocked|cracked|patched|modded|mod)\s*(apk|version|app)", re.I),
    re.compile(r"vip\s*(unlocked|free|membership)", re.I),
    re.compile(r"subscription\s*(unlocked|free|bypass)", re.I),
    re.compile(r"(no|removed?|stripped)\s*ads?", re.I),
    re.compile(r"ad[\s-]?free", re.I),
    re.compile(r"licen[sc]e\s*(bypass|unlocked|free|removed)", re.I),
    re.compile(r"full\s*(version|app)\s*(free|unlocked)", re.I),
    re.compile(r"happy\s*mod|liteapks\s*mod", re.I),
]


class VariantPolicy:
    @staticmethod
    def evaluate(title: str, tags: list[str]) -> tuple[bool, str]:
        text = " ".join([title] + tags)
        hit = signatures.cheat_tag_match(text)
        if hit:
            return False, f"cheat tag: {hit}"
        for pattern in MODIFIED_CLAIMS:
            if pattern.search(text):
                return False, f"modified claim: {pattern.pattern}"
        return True, "untouched"


class FreeAppPolicy(ABC):
    """Fail-closed price check. Unknown means NOT free."""

    @abstractmethod
    def is_free_on_play(self, package_name: str) -> bool:
        ...


class StaticFreePolicy(FreeAppPolicy):
    """For offline tests / callers that already know the Play price."""

    def __init__(self, free_packages: set[str]):
        self.free_packages = free_packages

    def is_free_on_play(self, package_name: str) -> bool:
        return package_name in self.free_packages


class HtmlSourceProvider(SourceProvider):
    """SourceProvider that fetches HTML and detects Cloudflare challenges."""

    def resolve(self, package_name: str) -> Optional[Candidate]:  # pragma: no cover
        return None

    def get_html(self, url: str, fetch) -> str | None:
        if not self.health.healthy(url):
            return None
        started = time.monotonic()
        try:
            body = fetch(url)
            if body is None:
                self.health.fail(url)
                return None
            if ("Just a moment" in body or "cf-chl" in body
                    or "Cloudflare" in body or "cf-error" in body):
                self.health.fail(url, cloudflare=True)
                return None
            self.health.success(url, time.monotonic() - started)
            return body
        except urllib.error.HTTPError as exc:
            self.health.fail(url, cloudflare=exc.code in (403, 503))
            return None
        except Exception:
            self.health.fail(url)
            return None

    @staticmethod
    def fetch(url: str) -> str:
        req = urllib.request.Request(url, headers={"User-Agent": CHROME_UA})
        with urllib.request.urlopen(req, timeout=20) as resp:
            return resp.read().decode("utf-8", "ignore")

    @staticmethod
    def final_url(url: str, fetch) -> str:
        return url


def _first_group(pattern: str, text: str, flags=0) -> str:
    match = re.search(pattern, text, flags)
    return match.group(1) if match else ""


class LiteApksResolver(HtmlSourceProvider):
    platform = "LiteAPKs"

    def resolve(self, package_name: str) -> Optional[Candidate]:
        queries = [package_name, package_name.rsplit(".", 1)[-1]]
        slug = None
        for query in queries:
            search_url = "https://liteapks.com/?s=" + urllib.parse.quote(query)
            search = self.get_html(search_url, self.fetch)
            if not search:
                continue
            slugs = re.findall(r'href="(https://liteapks\.com/[a-z0-9-]+\.html)"', search, re.I)
            term = package_name.rsplit(".", 1)[-1].lower()
            slug = next((s for s in slugs if term in s.lower()), None)
            if slug:
                break
        if not slug:
            return None
        page = self.get_html(slug, self.fetch)
        if not page:
            return None
        allowed, _ = VariantPolicy.evaluate(page[:4000], [])
        if not allowed:
            return None
        version = _first_group(r"(?:Version|v)\s*:?\s*([0-9][0-9A-Za-z.]+)", page, re.I)
        apk = _first_group(r'href="(https?://[^"]+\.apk[^"]*)"', page, re.I).replace("&amp;", "&")
        if not apk:
            return None
        return Candidate(package_name, slug.rsplit("/", 1)[-1].split(".")[0], version,
                         self.platform, apk, [])


class HappyModResolver(HtmlSourceProvider):
    platform = "HappyMod"

    def resolve(self, package_name: str) -> Optional[Candidate]:
        for base in ("https://happymod.to", "https://www.happymod.com"):
            body = self.get_html(base + "/api/search?keyword=" + package_name, self.fetch)
            if not body:
                continue
            try:
                root = json.loads(body)
            except ValueError:
                continue
            items = (root.get("data") or {}).get("list") if isinstance(root.get("data"), dict) else None
            items = items or root.get("list") or root.get("data")
            if not isinstance(items, list):
                continue
            for item in items:
                if not isinstance(item, dict):
                    continue
                if not (package_name.lower() in str(item.get("package_name", "")).lower()
                        or package_name.lower() in str(item.get("package", "")).lower()):
                    continue
                title = item.get("name", "")
                allowed, _ = VariantPolicy.evaluate(title, item.get("tags") or [])
                if not allowed:
                    continue
                path = item.get("download_url") or item.get("apk_url")
                if not path:
                    continue
                url = path if path.startswith("http") else base + (path if path.startswith("/") else "/" + path)
                return Candidate(package_name, title, item.get("version", ""),
                                 self.platform, url, [])
        return None


class MobilismResolver(HtmlSourceProvider):
    platform = "Mobilism"

    def resolve(self, package_name: str) -> Optional[Candidate]:
        query = package_name.rsplit(".", 1)[-1]
        search = self.get_html("https://www.mobilism.org/search?q=" + urllib.parse.quote(query),
                               self.fetch)
        if not search:
            return None
        topic = _first_group(r'href="([^"]*viewtopic\.php\?t=\d+[^"]*)"', search).replace("&amp;", "&")
        if not topic:
            return None
        page = self.get_html(topic, self.fetch)
        if not page:
            return None
        allowed, _ = VariantPolicy.evaluate(page[:4000], [])
        if not allowed:
            return None
        version = _first_group(r"[vV]ersion\s*:?\s*([0-9][0-9A-Za-z.]+)", page)
        apk = _first_group(r'href="(https?://[^"]+\.apk[^"]*)"', page, re.I).replace("&amp;", "&")
        if not apk:
            return None
        return Candidate(package_name, package_name.rsplit(".", 1)[-1], version,
                         self.platform, apk, [])


class MirrorFallback(HtmlSourceProvider):
    platform = "Mirror"

    def resolve(self, package_name: str) -> Optional[Candidate]:
        # APKMirror often 403s; health tracking skips it after repeated blocks.
        body = self.get_html(
            "https://www.apkmirror.com/?post_type=app_release&searchtype=apk&s=" + package_name,
            self.fetch,
        )
        if body:
            link = _first_group(r'href="(https://www\.apkmirror\.com/apk/[^"]+/)"', body)
            if link:
                detail = self.get_html(link, self.fetch)
                if detail:
                    allowed, _ = VariantPolicy.evaluate(detail[:4000], [])
                    if allowed:
                        version = _first_group(r"Version\s*([0-9][0-9A-Za-z.]+)", detail)
                        apk = _first_group(r'href="(https?://[^"]+\.apk[^"]*)"', detail,
                                           re.I).replace("&amp;", "&")
                        if apk:
                            return Candidate(package_name, package_name.rsplit(".", 1)[-1],
                                             version, "Mirror", apk, [])
        # Aptoide is the reliable public fallback (reuse existing adapter logic).
        from pipeline import AptoideProvider
        candidate = AptoideProvider(self.health).resolve(package_name)
        if candidate:
            candidate.source_platform = "Mirror"
        return candidate


class MirrorEngine:
    """Free-on-Play gate -> ordered mirror fan-out -> variant policy."""

    def __init__(self, free_policy: FreeAppPolicy, health: MirrorHealth | None = None):
        self.health = health or MirrorHealth()
        self.free_policy = free_policy
        self.resolvers: list[HtmlSourceProvider] = [
            LiteApksResolver(self.health),
            HappyModResolver(self.health),
            MobilismResolver(self.health),
            MirrorFallback(self.health),
        ]

    def resolve(self, package_name: str) -> Optional[Candidate]:
        if not self.free_policy.is_free_on_play(package_name):
            return None
        for resolver in self.resolvers:
            candidate = resolver.resolve(package_name)
            if not candidate:
                continue
            allowed, _ = VariantPolicy.evaluate(candidate.display_name, candidate.tags)
            if allowed:
                return candidate
        return None
