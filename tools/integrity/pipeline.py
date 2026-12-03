"""Backend ingestion + validation pipeline.

Order of operations:
  1. source adapters resolve a candidate (health-monitored, legitimate sources),
  2. anti-cheat metadata filter,
  3. static APK scan (manifest, signature, DEX markers),
  4. normalized JSON with an honest attestation.

There is deliberately no paid-to-free / LVL-bypass path and no PRO_UNLOCKED
or AD_REMOVED classification. See README.md for the rationale.
"""
from __future__ import annotations

import json
import time
import urllib.error
import urllib.request
from abc import ABC, abstractmethod
from dataclasses import dataclass
from typing import Optional
from urllib.parse import urlparse

import signatures
from apk_scanner import ScanResult, scan

UA = "iOS27AppStore/1.0 (integrity-gated)"


@dataclass
class Candidate:
    package_name: str
    display_name: str
    version: str
    source_platform: str
    download_url: str
    tags: list[str]
    split_urls: list[str] | None = None
    obb_urls: list[str] | None = None


class MirrorHealth:
    MAX_FAILURES = 3

    def __init__(self):
        self._hosts: dict[str, dict] = {}

    def _host(self, url: str) -> str:
        return urlparse(url).netloc

    def healthy(self, url: str) -> bool:
        h = self._hosts.get(self._host(url))
        return h is None or (not h["cf"] and h["fails"] < self.MAX_FAILURES)

    def success(self, url: str, latency: float) -> None:
        self._hosts[self._host(url)] = {"fails": 0, "cf": False, "latency": latency}

    def fail(self, url: str, cloudflare: bool = False) -> None:
        h = self._hosts.setdefault(self._host(url), {"fails": 0, "cf": False, "latency": 0})
        h["fails"] += 1
        h["cf"] = h["cf"] or cloudflare


class SourceProvider(ABC):
    platform: str

    def __init__(self, health: MirrorHealth):
        self.health = health

    @abstractmethod
    def resolve(self, package_name: str) -> Optional[Candidate]:
        ...

    def _json(self, url: str):
        if not self.health.healthy(url):
            return None
        started = time.monotonic()
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=20) as resp:
                body = resp.read().decode("utf-8", "ignore")
                latency = time.monotonic() - started
                if "Cloudflare" in body or "cf-error" in body:
                    self.health.fail(url, cloudflare=True)
                    return None
                self.health.success(url, latency)
                return json.loads(body)
        except urllib.error.HTTPError as exc:
            self.health.fail(url, cloudflare=exc.code in (403, 503))
            return None
        except Exception:
            self.health.fail(url)
            return None


class FdroidProvider(SourceProvider):
    platform = "F-Droid"

    def resolve(self, package_name: str) -> Optional[Candidate]:
        root = self._json(f"https://f-droid.org/api/v1/packages/{package_name}")
        if not root:
            return None
        code = str(root.get("suggestedVersionCode", ""))
        for version in root.get("versions", []):
            if str(version.get("versionCode")) == code and version.get("apkName"):
                return Candidate(
                    package_name=package_name,
                    display_name=package_name,
                    version=version.get("version", ""),
                    source_platform=self.platform,
                    download_url=f"https://f-droid.org/repo/{version['apkName']}",
                    tags=[],
                )
        return None


class AptoideProvider(SourceProvider):
    platform = "Aptoide"

    def resolve(self, package_name: str) -> Optional[Candidate]:
        root = self._json(
            "https://ws75.aptoide.com/api/7/app/getMeta?package_name=" + package_name
        ) or self._json(
            "https://ws75.aptoide.com/api/7/apps/search?query=" + package_name + "&limit=3"
        )
        if not root:
            return None
        file = (
            root.get("data", {}).get("file")
            or root.get("nodes", {}).get("meta", {}).get("data", {}).get("file")
        )
        if not file:
            for item in root.get("datalist", {}).get("list", []):
                if item.get("package") == package_name:
                    file = item.get("file")
                    break
        if not file:
            return None
        url = file.get("path") or file.get("path_alt")
        if not url:
            return None
        return Candidate(
            package_name=package_name,
            display_name=package_name,
            version=file.get("vername", ""),
            source_platform=self.platform,
            download_url=url,
            tags=[],
        )


def classify(platform: str) -> str:
    if platform == "F-Droid":
        return "OPEN_SOURCE"
    if platform == "Google Play":
        return "UNTOUCHED_OFFICIAL"
    return "FREE_PUBLIC"


def validate(candidate: Candidate, apk_path: str, expected_package: str) -> dict:
    """Return a normalized result dict; verified_clean is True only on attestation."""
    def rejected(reason: str, detail: str = "") -> dict:
        return {
            "package_name": candidate.package_name,
            "display_name": candidate.display_name,
            "version": candidate.version,
            "source_platform": candidate.source_platform,
            "download_url": candidate.download_url,
            "sha256": "",
            "release_type": classify(candidate.source_platform),
            "verified_clean": False,
            "has_split_apks": bool(candidate.split_urls),
            "rejection_reason": reason,
            "detail": detail,
        }

    tag_hit = signatures.cheat_tag_match(" ".join([candidate.display_name] + candidate.tags))
    if tag_hit:
        return rejected("CHEAT_TAG", f"matched: {tag_hit}")

    result: ScanResult = scan(apk_path)  # type: ignore[assignment]
    if result.intrusive_permissions:
        return rejected("OVERLAY_PERMISSION", ", ".join(result.intrusive_permissions))
    if result.manifest_package and result.manifest_package != expected_package:
        return rejected("PACKAGE_MISMATCH", result.manifest_package)
    if not result.has_signature:
        return rejected("MISSING_SIGNATURE")
    if result.category:
        return rejected(result.category.upper() + "_DEX", str(result.marker_hit))

    return {
        "package_name": candidate.package_name,
        "display_name": candidate.display_name,
        "version": candidate.version or result.version_name,
        "source_platform": candidate.source_platform,
        "download_url": candidate.download_url,
        "sha256": result.sha256,
        "release_type": classify(candidate.source_platform),
        "verified_clean": True,
        "has_split_apks": bool(candidate.split_urls) or result.dex_files > 1,
    }


class Pipeline:
    def __init__(self):
        self.health = MirrorHealth()
        self.providers: list[SourceProvider] = [
            FdroidProvider(self.health),
            AptoideProvider(self.health),
        ]

    def resolve(self, package_name: str) -> Optional[Candidate]:
        for provider in self.providers:
            candidate = provider.resolve(package_name)
            if candidate:
                return candidate
        return None
