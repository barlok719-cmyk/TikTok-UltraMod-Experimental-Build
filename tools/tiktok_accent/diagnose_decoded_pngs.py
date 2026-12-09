# Diagnostic helper retained for no-theme TikTok 48.1.3 build validation.
#!/usr/bin/env python3
"""Diagnose PNG-named resources after ReVanced/Apktool decodes the merged APK."""
from __future__ import annotations
import argparse
import hashlib
import io
import zipfile
from pathlib import Path
from PIL import Image, UnidentifiedImageError

TARGETS = {"a00.png", "a09.png", "a0b.png", "a0h.png", "a0p.png",
           "a0q.png", "a0x.png", "a1_.png", "a1m.png", "a1s.png"}
PNG = b"\x89PNG\r\n\x1a\n"

def describe(label: str, data: bytes) -> str:
    magic = data[:24]
    try:
        with Image.open(io.BytesIO(data)) as im:
            im.verify()
            image = f"Pillow={im.format} {im.size} {im.mode}"
    except (UnidentifiedImageError, OSError, ValueError):
        image = "Pillow=unrecognized"
    return (f"{label} | bytes={len(data)} | sha256={hashlib.sha256(data).hexdigest()} "
            f"| png_signature={data.startswith(PNG)} | magic={magic.hex(' ')} | {image}")

def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("--apk", required=True, type=Path)
    p.add_argument("--decoded-dir", required=True, type=Path)
    p.add_argument("--output", required=True, type=Path)
    a = p.parse_args()
    lines = ["Decoded PNG resource diagnostics", f"APK={a.apk}", f"decoded_dir={a.decoded_dir}", ""]
    lines.append("=== Source APK ZIP entries ===")
    with zipfile.ZipFile(a.apk) as z:
        found = 0
        for info in z.infolist():
            if Path(info.filename).name in TARGETS:
                found += 1
                lines.append(describe(f"ZIP {info.filename} crc={info.CRC:08x}", z.read(info)))
        lines.append(f"matching_source_entries={found}")
    lines += ["", "=== Decoded target resources ==="]
    found = 0
    if a.decoded_dir.exists():
        for path in sorted(a.decoded_dir.rglob("*.png")):
            if path.name in TARGETS:
                found += 1
                lines.append(describe(f"DECODED {path.relative_to(a.decoded_dir)}", path.read_bytes()))
        lines.append(f"matching_decoded_targets={found}")
        lines += ["", "=== All decoded .png files without PNG signature (first 300) ==="]
        bad = []
        for path in a.decoded_dir.rglob("*.png"):
            data = path.read_bytes()
            if data and not data.startswith(PNG):
                bad.append(describe(f"DECODED {path.relative_to(a.decoded_dir)}", data))
        lines.extend(bad[:300])
        lines.append(f"total_decoded_png_signature_mismatches={len(bad)}")
    else:
        lines.append("DECODED DIRECTORY DOES NOT EXIST")
    a.output.parent.mkdir(parents=True, exist_ok=True)
    a.output.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines[:40]))
    print(f"Full decoded-resource diagnostics written to {a.output}")

if __name__ == "__main__":
    main()
