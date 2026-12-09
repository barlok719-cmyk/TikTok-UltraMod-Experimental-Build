#!/usr/bin/env python3
"""Normalize image payloads stored under .png resource names for Apktool/AAPT2.

TikTok APKs may contain WebP (or another Pillow-supported image format) bytes
inside ZIP entries ending in .png. Android can decode those payloads at runtime,
but AAPT2 rejects them when ReVanced recompiles decoded resources. This tool
transcodes only such mismatched .png entries to PNG pixel data while preserving
their resource paths and all other ZIP entries.
"""
from __future__ import annotations

import argparse
import collections
import io
import sys
import zipfile
from pathlib import Path

from PIL import Image, UnidentifiedImageError

PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"


def normalize(source: Path, output: Path) -> int:
    changed: list[str] = []
    failed: list[str] = []
    scanned = 0
    duplicate_png_entries = 0
    output.parent.mkdir(parents=True, exist_ok=True)

    with zipfile.ZipFile(source, "r") as zin, zipfile.ZipFile(output, "w") as zout:
        infos = zin.infolist()
        png_names = [i.filename for i in infos if not i.is_dir() and i.filename.lower().endswith(".png")]
        counts = collections.Counter(png_names)
        duplicate_png_entries = sum(count - 1 for count in counts.values() if count > 1)
        for info in infos:
            # Read by ZipInfo, not filename: APKEditor merges can contain duplicate
            # resource paths, and ZipFile.read(name) silently returns the last copy.
            # Apktool may extract a different duplicate, leaving malformed bytes behind.
            data = zin.read(info)
            if not info.is_dir() and info.filename.lower().endswith(".png"):
                scanned += 1
            if (not info.is_dir() and info.filename.lower().endswith(".png")
                    and data and not data.startswith(PNG_SIGNATURE)):
                try:
                    with Image.open(io.BytesIO(data)) as image:
                        image.load()
                        mode = "RGBA" if "A" in image.getbands() else "RGB"
                        buffer = io.BytesIO()
                        image.convert(mode).save(buffer, format="PNG", optimize=False)
                        data = buffer.getvalue()
                        changed.append(info.filename)
                except (UnidentifiedImageError, OSError, ValueError) as exc:
                    failed.append(f"{info.filename}: {exc}")
            clone = zipfile.ZipInfo(info.filename, info.date_time)
            clone.compress_type = info.compress_type
            clone.comment = info.comment
            clone.extra = info.extra
            clone.internal_attr = info.internal_attr
            clone.external_attr = info.external_attr
            clone.create_system = info.create_system
            clone.flag_bits = info.flag_bits
            zout.writestr(clone, data)

    if failed:
        output.unlink(missing_ok=True)
        print("Unrecognized non-PNG image payloads:", file=sys.stderr)
        for item in failed:
            print(f"  {item}", file=sys.stderr)
        raise SystemExit(2)

    print(f"PNG resource normalization: scanned {scanned} .png entries; duplicate entries {duplicate_png_entries}; converted {len(changed)} mismatched image(s).")
    for name in changed:
        print(f"  {name}")
    if not changed:
        output.unlink(missing_ok=True)
    return len(changed)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    normalize(args.apk, args.output)


if __name__ == "__main__":
    main()
