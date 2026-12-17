#!/usr/bin/env python3
"""Replace launcher/system-splash PNG icons via in-place zip inject (same as cfx)."""
from __future__ import annotations

import hashlib
import io
import os
import re
import shutil
import subprocess
import sys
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


def collect_png_targets(apk: Path, aapt: str | None) -> list[str]:
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()

    targets: set[str] = set()
    if aapt:
        try:
            out = subprocess.check_output(
                [aapt, "dump", "badging", str(apk)], text=True, stderr=subprocess.DEVNULL
            )
        except subprocess.CalledProcessError:
            out = ""
        for m in re.finditer(r"(?:icon|round-icon)='([^']+)'", out):
            ref = m.group(1).lstrip("/")
            base = Path(ref).name
            for n in names:
                if n.endswith(".png") and (n == ref or n.endswith("/" + base)):
                    if "mipmap" in n or "drawable" in n:
                        targets.add(n)

    for n in names:
        if not n.endswith(".png"):
            continue
        low = n.lower()
        if "mipmap" in low and any(
            k in low for k in ("launcher", "ic_launcher", "/icon", "/c.png")
        ):
            targets.add(n)

    return sorted(targets)


def png_bytes(src: Path, size: int) -> bytes:
    im = Image.open(src).convert("RGBA")
    im = im.resize((size, size), Image.Resampling.LANCZOS)
    bg = Image.new("RGB", (size, size), (0, 0, 0))
    bg.paste(im, mask=im.split()[-1])
    buf = io.BytesIO()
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

    if not merged.is_file():
        raise SystemExit(f"merged apk missing: {merged}")
    if not icon.is_file():
        raise SystemExit(f"icon missing: {icon}")

    before = payloads(merged)
    targets = collect_png_targets(merged, find_aapt())
    if not targets:
        raise SystemExit("No launcher/mipmap PNG icon entries found for system splash")

    stage = Path("splash-icon-stage")
    if stage.exists():
        shutil.rmtree(stage)
    stage.mkdir(parents=True)

    written: list[str] = []
    for entry in targets:
        data = png_bytes(icon, density_size(entry))
        dest = stage / entry
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_bytes(data)
        written.append(entry)

    shutil.copyfile(merged, out_apk)
    # Same in-place update used for drawable/cfx
    cmd = ["zip", "-q", "-X", str(out_apk.resolve())] + written
    subprocess.check_call(cmd, cwd=str(stage.resolve()))

    after = payloads(out_apk)
    if before != after:
        raise SystemExit("DEX/native payload changed during splash icon inject")

    for entry in written:
        with zipfile.ZipFile(out_apk) as z:
            injected = z.read(entry)
        expected = (stage / entry).read_bytes()
        if injected != expected:
            raise SystemExit(f"Inject verify failed for {entry}")

    print("OK: system-splash/launcher PNG icons replaced via zip -X:")
    for entry in written:
        print(f"  - {entry}")
    print(f"Verified {len(after)} DEX/native payloads unchanged")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
