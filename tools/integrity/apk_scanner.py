"""Static APK inspection: hashes, binary-manifest checks, signature presence
and a streaming DEX marker scan. Nothing is executed or modified.
"""
from __future__ import annotations

import hashlib
import struct
import zipfile
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable

from signatures import (
    APK_SIG_MAGIC,
    INJECTOR_DEX,
    INTRUSIVE_PERMISSIONS,
    LICENSE_BYPASS_DEX,
    MOD_MENU_DEX,
)


@dataclass
class ScanResult:
    sha256: str
    size: int
    dex_files: int
    has_signature: bool
    manifest_package: str
    permissions: list[str]
    version_name: str
    marker_hit: str | None
    category: str | None  # mod_menu | injector | license_bypass

    @property
    def intrusive_permissions(self) -> list[str]:
        return [p for p in self.permissions if p in INTRUSIVE_PERMISSIONS]


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(64 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def axml_strings(data: bytes, limit: int = 20000) -> list[str]:
    """Extract strings from a binary AndroidManifest.xml string pool.

    Walks top-level resource chunks and decodes the first STRING_POOL chunk.
    Returns a best-effort list; malformed input yields a partial list.
    """
    out: list[str] = []
    pos = 0
    while pos + 8 <= len(data):
        ctype, header_size, chunk_size = struct.unpack_from("<HHI", data, pos)
        if chunk_size < 8 or pos + chunk_size > len(data):
            break
        if ctype == 0x0001 and header_size >= 28:  # RES_STRING_POOL_TYPE
            str_count, _style_count, flags, strings_start = struct.unpack_from(
                "<IIII", data, pos + 8
            )
            utf8 = bool(flags & 0x100)
            offsets_at = pos + header_size
            strings_at = pos + strings_start
            for i in range(min(str_count, limit)):
                if offsets_at + i * 4 + 4 > len(data):
                    break
                rel = struct.unpack_from("<I", data, offsets_at + i * 4)[0]
                cur = strings_at + rel
                try:
                    if utf8:
                        # UTF-8 strings store (u8 or u16) byte-length then char-length.
                        blen = data[cur]
                        cur += 1
                        if blen & 0x80:
                            blen = ((blen & 0x7F) << 8) | data[cur]
                            cur += 1
                        clen = data[cur]
                        cur += 1
                        if clen & 0x80:
                            clen = ((clen & 0x7F) << 8) | data[cur]
                            cur += 1
                        out.append(data[cur:cur + blen].decode("utf-8", "ignore"))
                    else:
                        nlen = struct.unpack_from("<H", data, cur)[0]
                        cur += 2
                        if nlen & 0x8000:
                            nlen = ((nlen & 0x7FFF) << 16) | struct.unpack_from("<H", data, cur)[0]
                            cur += 2
                        out.append(data[cur:cur + nlen * 2].decode("utf-16-le", "ignore"))
                except (IndexError, struct.error):
                    continue
            break
        pos += chunk_size
    return out


def _chunk_scan(data: bytes, markers: Iterable[bytes]) -> str | None:
    markers = list(markers)
    if not markers:
        return None
    overlap = max(len(m) for m in markers) - 1
    carry = b""
    with_data = data
    pos = 0
    step = 64 * 1024
    while pos < len(with_data):
        chunk = carry + with_data[pos:pos + step]
        pos += step
        for marker in markers:
            if marker in chunk:
                return marker.decode("ascii")
        carry = chunk[-overlap:] if overlap > 0 else b""
    return None


def scan(path: Path | str) -> ScanResult:
    path = Path(path)
    sha = sha256_file(path)
    dex_count = 0
    marker = None
    category = None
    has_sig = False
    strings: list[str] = []

    all_markers = (
        [(m.encode(), "mod_menu") for m in MOD_MENU_DEX]
        + [(m.encode(), "injector") for m in INJECTOR_DEX]
        + [(m.encode(), "license_bypass") for m in LICENSE_BYPASS_DEX]
    )
    with zipfile.ZipFile(path) as zf:
        for name in zf.namelist():
            upper = name.upper()
            if name.startswith("META-INF/") and upper.endswith((".RSA", ".DSA", ".EC")):
                has_sig = True
            if name == "AndroidManifest.xml":
                strings = axml_strings(zf.read(name))
            if upper.endswith(".DEX"):
                dex_count += 1
                if marker is None:
                    raw = zf.read(name)
                    hit = _chunk_scan(raw, (m for m, _ in all_markers))
                    if hit:
                        marker = hit
                        category = next(c for m, c in all_markers if m.decode() == hit)

    if not has_sig and APK_SIG_MAGIC in path.read_bytes():
        has_sig = True

    package = next(
        (s for s in strings if s.count(".") >= 1 and re_full_package(s)), ""
    )
    permissions = [s for s in strings if s.startswith("android.permission.")]
    version = next(
        (s for s in strings if re_version(s)), ""
    )
    return ScanResult(
        sha256=sha,
        size=path.stat().st_size,
        dex_files=dex_count,
        has_signature=has_sig,
        manifest_package=package,
        permissions=permissions,
        version_name=version,
        marker_hit=marker,
        category=category,
    )


def re_full_package(value: str) -> bool:
    return bool(__import__("re").fullmatch(r"[a-z][a-z0-9_]*(\.[a-z0-9_]+)+", value))


def re_version(value: str) -> bool:
    return bool(__import__("re").fullmatch(r"\d+(\.\d+){0,3}", value)) and len(value) <= 24
