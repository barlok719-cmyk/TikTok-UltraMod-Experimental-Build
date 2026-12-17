#!/usr/bin/env python3
"""Replace the launcher/system-splash icon with UltraMod art via zip inject.

Avoids APKEditor rebuild/style registration, which failed on 48.2.3 builds.
DEX/native payloads are untouched. Same technique as drawable/cfx injection.
"""
from __future__ import annotations

import hashlib
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

from PIL import Image


def payloads(path: Path) -> dict[str, str]:
    with zipfile.ZipFile(path) as z:
        return {
            name: hashlib.sha256(z.read(name)).hexdigest()
            for name in z.namelist()
            if re.fullmatch(r"classes(?:[0-9]+)?\.dex", name)
            or (name.startswith("lib/") and name.endswith(".so"))
        }


def find_aapt() -> str | None:
    sdk = Path("/usr/lib/android-sdk")
    # GitHub runners use ANDROID_SDK_ROOT
    import os

    root = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    candidates: list[Path] = []
    if root:
        candidates.extend(Path(root).glob("build-tools/*/aapt"))
    candidates.extend(sdk.glob("build-tools/*/aapt"))
    if not candidates:
        return None
    return str(sorted(candidates, key=lambda p: p.as_posix())[-1])


def icon_entries_from_badging(apk: Path, aapt: str | None) -> list[str]:
    """Return likely icon zip paths from aapt badging + zip listing."""
    names: set[str] = set()
    with zipfile.ZipFile(apk) as z:
        all_names = z.namelist()

    if aapt:
        try:
            out = subprocess.check_output([aapt, "dump", "badging", str(apk)], text=True, stderr=subprocess.DEVNULL)
        except subprocess.CalledProcessError:
            out = ""
        for m in re.finditer(r"(?:icon|round-icon)='([^']+)'", out):
            # values like res/mipmap-anydpi-v26/ic_launcher.xml or res/mipmap-xxxhdpi/c.webp
            ref = m.group(1).lstrip("/")
            names.add(ref)
            # also match density variants for same basename
            base = Path(ref).name
            for n in all_names:
                if n.endswith("/" + base) and ("mipmap" in n or "drawable" in n):
                    names.add(n)

    # Fallbacks: common launcher icon payload paths in TikTok
    for n in all_names:
        low = n.lower()
        if not (low.endswith(".png") or low.endswith(".webp")):
            continue
        if "mipmap" in low and any(k in low for k in ("launcher", "ic_launcher", "/c.png", "/c.webp", "/icon")):
            names.add(n)

    # Prefer binary images over adaptive XML
    ranked = sorted(
        names,
        key=lambda n: (
            0 if n.endswith((".png", ".webp")) else 1,
            0 if "xxxhdpi" in n or "xxhdpi" in n else 1,
            n,
        ),
    )
    return ranked


def resize_icon(src: Path, size: int) -> bytes:
    im = Image.open(src).convert("RGBA")
    im = im.resize((size, size), Image.Resampling.LANCZOS)
    # Write PNG bytes
    import io

    buf = io.BytesIO()
    # Prefer RGB black bg for splash reliability on older decode paths
    bg = Image.new("RGB", (size, size), (0, 0, 0))
    bg.paste(im, mask=im.split()[-1] if im.mode == "RGBA" else None)
    bg.save(buf, format="PNG", optimize=True)
    return buf.getvalue()


def main() -> int:
    if len(sys.argv) != 5:
        print(
            "usage: apply_splash_activity_theme.py <merged.apk> <icon.png> <APKEditor.jar> <out.apk>",
            file=sys.stderr,
        )
        return 2

    merged = Path(sys.argv[1])
    icon = Path(sys.argv[2])
    _apkeditor = Path(sys.argv[3])  # unused; kept for workflow call compatibility
    out_apk = Path(sys.argv[4])

    if not merged.is_file() or merged.stat().st_size == 0:
        raise SystemExit(f"merged apk missing: {merged}")
    if not icon.is_file() or icon.stat().st_size == 0:
        raise SystemExit(f"icon missing: {icon}")

    before = payloads(merged)
    aapt = find_aapt()
    candidates = icon_entries_from_badging(merged, aapt)
    if not candidates:
        raise SystemExit("No launcher/mipmap icon entries found to replace for system splash")

    # Build replacement PNGs at common densities
    sizes = {
        "xxxhdpi": 192,
        "xxhdpi": 144,
        "xhdpi": 96,
        "hdpi": 72,
        "mdpi": 48,
        "any": 192,
    }

    replacements: dict[str, bytes] = {}
    with zipfile.ZipFile(merged) as z:
        for entry in candidates:
            if entry.endswith(".xml"):
                # skip adaptive XML — replacing PNG/webp layers is enough for many splash paths
                continue
            if entry not in z.namelist():
                continue
            size = 192
            for dens, s in sizes.items():
                if dens in entry:
                    size = s
                    break
            data = resize_icon(icon, size)
            # If original was webp, still inject PNG bytes under same name only if png;
            # for webp names, write PNG anyway may break — convert only png targets
            if entry.endswith(".webp"):
                # keep trying: some loaders accept; safer skip webp
                continue
            if entry.endswith(".png"):
                replacements[entry] = data

    if not replacements:
        # Last resort: replace any mipmap-*/ic_launcher.png style paths
        with zipfile.ZipFile(merged) as z:
            for n in z.namelist():
                if "mipmap" in n and n.endswith(".png") and "launcher" in n.lower():
                    replacements[n] = resize_icon(icon, 192)

    if not replacements:
        raise SystemExit(
            "Found icon candidates but none were replaceable PNG entries: "
            + ", ".join(candidates[:12])
        )

    # Zip inject: copy APK then overwrite entries
    shutil.copyfile(merged, out_apk)
    # zipfile does not support delete; use temp rebuild for replaced names only
    tmp = Path(tempfile.mkstemp(suffix=".apk")[1])
    try:
        with zipfile.ZipFile(merged, "r") as zin, zipfile.ZipFile(tmp, "w") as zout:
            for info in zin.infolist():
                data = zin.read(info.filename)
                if info.filename in replacements:
                    data = replacements[info.filename]
                    # store uncompressed-ish; use deflated default
                    info.filename = info.filename
                # preserve compression type where possible
                zout.writestr(info, data)
        shutil.move(str(tmp), str(out_apk))
    finally:
        if tmp.exists():
            tmp.unlink(missing_ok=True)

    after = payloads(out_apk)
    if before != after:
        raise SystemExit("DEX/native payload changed during splash icon inject")

    print("OK: system-splash/launcher PNG icon entries replaced:")
    for name in sorted(replacements):
        print(f"  - {name} ({len(replacements[name])} bytes)")
    print(f"Verified {len(after)} DEX/native payloads unchanged")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
