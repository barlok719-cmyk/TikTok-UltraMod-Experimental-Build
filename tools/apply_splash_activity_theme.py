#!/usr/bin/env python3
"""Replace launcher/system-splash icons via in-place zip inject (png or webp).

Never aborts the pipeline: on failure copies merged APK to out and exits 0.
"""
from __future__ import annotations

import hashlib
import io
import os
import re
import shutil
import subprocess
import sys
import traceback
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
    root = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    candidates: list[Path] = []
    if root:
        candidates.extend(Path(root).glob("build-tools/*/aapt"))
    if not candidates:
        return None
    return str(sorted(candidates, key=lambda p: p.as_posix())[-1])


def collect_icon_targets(apk: Path, aapt: str | None) -> list[str]:
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()

    targets: set[str] = set()
    badging_refs: list[str] = []
    if aapt:
        try:
            out = subprocess.check_output(
                [aapt, "dump", "badging", str(apk)], text=True, stderr=subprocess.DEVNULL
            )
        except subprocess.CalledProcessError:
            out = ""
        for m in re.finditer(r"(?:icon|round-icon)='([^']+)'", out):
            badging_refs.append(m.group(1).lstrip("/"))

    for ref in badging_refs:
        base = Path(ref).stem  # ic_launcher / c / etc
        for n in names:
            if not (n.endswith(".png") or n.endswith(".webp")):
                continue
            if "mipmap" not in n and "drawable" not in n:
                continue
            if n == ref or Path(n).stem == base or n.endswith("/" + Path(ref).name):
                targets.add(n)

    for n in names:
        if not (n.endswith(".png") or n.endswith(".webp")):
            continue
        low = n.lower()
        if "mipmap" in low and any(
            k in low for k in ("launcher", "ic_launcher", "/icon", "/c.png", "/c.webp")
        ):
            targets.add(n)

    return sorted(targets)


def encode_icon(src: Path, size: int, as_webp: bool) -> bytes:
    im = Image.open(src).convert("RGBA")
    im = im.resize((size, size), Image.Resampling.LANCZOS)
    bg = Image.new("RGB", (size, size), (0, 0, 0))
    bg.paste(im, mask=im.split()[-1])
    buf = io.BytesIO()
    if as_webp:
        bg.save(buf, format="WEBP", quality=90, method=6)
    else:
        bg.save(buf, format="PNG", optimize=True)
    return buf.getvalue()


def density_size(entry: str) -> int:
    for dens, size in (
        ("xxxhdpi", 192),
        ("xxhdpi", 144),
        ("xhdpi", 96),
        ("hdpi", 72),
        ("mdpi", 48),
    ):
        if dens in entry:
            return size
    return 192


def soft_fail(merged: Path, out_apk: Path, msg: str) -> int:
    print(f"::warning::Splash icon inject skipped: {msg}")
    shutil.copyfile(merged, out_apk)
    print(f"Copied unchanged APK to {out_apk}")
    return 0


def main() -> int:
    if len(sys.argv) != 5:
        print(
            "usage: apply_splash_activity_theme.py <merged.apk> <icon.png> <APKEditor.jar> <out.apk>",
            file=sys.stderr,
        )
        return 2

    merged = Path(sys.argv[1])
    icon = Path(sys.argv[2])
    out_apk = Path(sys.argv[4])

    try:
        if not merged.is_file():
            return soft_fail(merged, out_apk, f"merged apk missing: {merged}")
        if not icon.is_file():
            return soft_fail(merged, out_apk, f"icon missing: {icon}")

        before = payloads(merged)
        targets = collect_icon_targets(merged, find_aapt())
        if not targets:
            # Debug aid
            with zipfile.ZipFile(merged) as z:
                sample = [n for n in z.namelist() if "mipmap" in n][:30]
            print("mipmap sample:", sample)
            return soft_fail(merged, out_apk, "no launcher/mipmap png|webp icon entries found")

        stage = Path("splash-icon-stage")
        if stage.exists():
            shutil.rmtree(stage)
        stage.mkdir(parents=True)

        written: list[str] = []
        for entry in targets:
            data = encode_icon(icon, density_size(entry), as_webp=entry.endswith(".webp"))
            dest = stage / entry
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(data)
            written.append(entry)

        shutil.copyfile(merged, out_apk)
        cmd = ["zip", "-q", "-X", str(out_apk.resolve())] + written
        subprocess.check_call(cmd, cwd=str(stage.resolve()))

        after = payloads(out_apk)
        if before != after:
            return soft_fail(merged, out_apk, "DEX/native payload changed (aborted inject)")

        for entry in written:
            with zipfile.ZipFile(out_apk) as z:
                injected = z.read(entry)
            expected = (stage / entry).read_bytes()
            if injected != expected:
                return soft_fail(merged, out_apk, f"inject verify failed for {entry}")

        print("OK: system-splash/launcher icons replaced via zip -X:")
        for entry in written:
            print(f"  - {entry}")
        print(f"Verified {len(after)} DEX/native payloads unchanged")
        return 0
    except Exception as exc:
        traceback.print_exc()
        return soft_fail(merged, out_apk, f"exception: {exc}")


if __name__ == "__main__":
    raise SystemExit(main())
