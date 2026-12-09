#!/usr/bin/env python3
"""Read-only inventory of TikTok accent-related Android resources.

This is an independent diagnostic helper. It does not modify APKs or resource files.
It inventories red-family theme values, attribute indirections, badge shape fills,
and indexed PNG palettes so version-specific patch fingerprints can be reviewed.
"""
from __future__ import annotations

import argparse
import json
import re
import struct
from pathlib import Path
from xml.etree import ElementTree as ET

HEX = re.compile(r"^#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
ANDROID = "{http://schemas.android.com/apk/res/android}"


def rgb(value: str) -> tuple[int, int, int] | None:
    value = value.strip()
    if not HEX.fullmatch(value):
        return None
    raw = value.lstrip("#")
    if len(raw) == 8:
        raw = raw[2:]
    number = int(raw, 16)
    return (number >> 16 & 255, number >> 8 & 255, number & 255)


def red_family(value: str) -> bool:
    channels = rgb(value)
    if channels is None:
        return False
    r, g, b = (c / 255 for c in channels)
    maximum, minimum = max(r, g, b), min(r, g, b)
    delta = maximum - minimum
    saturation = 0 if maximum == 0 else delta / maximum
    if saturation < 0.30 or maximum < 0.30:
        return False
    if delta == 0:
        return False
    if maximum == r:
        hue = ((g - b) / delta) % 6
    elif maximum == g:
        hue = (b - r) / delta + 2
    else:
        hue = (r - g) / delta + 4
    hue *= 60
    return hue >= 330 or hue <= 20


def indexed_png_palette(path: Path) -> dict | None:
    data = path.read_bytes()
    if len(data) < 33 or data[:8] != b"\x89PNG\r\n\x1a\n" or data[25] != 3:
        return None
    at = 8
    while at + 12 <= len(data):
        size = struct.unpack_from(">I", data, at)[0]
        kind = data[at + 4:at + 8]
        if size > len(data) or at + 12 + size > len(data):
            return None
        if kind == b"PLTE":
            chunk = data[at + 8:at + 8 + size]
            colors = ["#%02X%02X%02X" % tuple(chunk[i:i + 3]) for i in range(0, len(chunk) - 2, 3)]
            matches = [color for color in colors if red_family(color)]
            return {"palette_entries": len(colors), "red_family_entries": matches} if matches else None
        if kind == b"IEND":
            break
        at += 12 + size
    return None


def run(root: Path, output: Path) -> dict:
    res = root / "res"
    if not res.is_dir():
        raise FileNotFoundError("decoded resource root must contain res/")
    colors: dict[str, str] = {}
    attrs: set[str] = set()
    xml_files = sorted(res.rglob("*.xml"))
    for path in xml_files:
        if not path.parent.name.startswith("values"):
            continue
        try:
            tree = ET.parse(path)
        except ET.ParseError:
            continue
        for node in tree.iter():
            name = node.attrib.get("name")
            if node.tag == "color" and name and red_family(node.text or ""):
                colors[name] = (node.text or "").strip()
            if node.tag == "attr" and name:
                attrs.add(name)

    theme_items = []
    for path in xml_files:
        if not path.parent.name.startswith("values"):
            continue
        try:
            tree = ET.parse(path)
        except ET.ParseError:
            continue
        for style in tree.iter("style"):
            style_name = style.attrib.get("name", "")
            for item in style.findall("item"):
                item_name = item.attrib.get("name", "")
                value = (item.text or "").strip()
                if value.startswith("#") and red_family(value):
                    theme_items.append({"file": str(path.relative_to(root)), "style": style_name, "item": item_name, "value": value})
                elif value.startswith("@color/") and value.split("/", 1)[1] in colors:
                    theme_items.append({"file": str(path.relative_to(root)), "style": style_name, "item": item_name, "value": value, "resolved": colors[value.split("/", 1)[1]]})
                elif value.startswith("?attr/"):
                    theme_items.append({"file": str(path.relative_to(root)), "style": style_name, "item": item_name, "value": value})

    shapes = []
    for path in xml_files:
        if path.parent.name.startswith("values"):
            continue
        try:
            tree = ET.parse(path)
        except ET.ParseError:
            continue
        root_node = tree.getroot()
        if root_node.tag != "shape":
            continue
        for solid in root_node.findall(".//solid"):
            value = solid.attrib.get(ANDROID + "color", "")
            resolved = colors.get(value.split("/", 1)[1]) if value.startswith("@color/") else value
            if red_family(resolved or ""):
                shapes.append({"file": str(path.relative_to(root)), "fill": value, "resolved": resolved})

    pngs = []
    for path in sorted(res.rglob("*.png")):
        try:
            palette = indexed_png_palette(path)
        except OSError:
            continue
        if palette:
            pngs.append({"file": str(path.relative_to(root)), **palette})

    result = {
        "scope": "read-only decoded TikTok resources",
        "summary": {
            "values_xml_files": sum(1 for p in xml_files if p.parent.name.startswith("values")),
            "all_xml_files": len(xml_files),
            "red_family_color_names": len(colors),
            "declared_attribute_names": len(attrs),
            "red_family_theme_items_and_attribute_chains": len(theme_items),
            "red_family_shape_fills": len(shapes),
            "indexed_pngs_with_red_palette": len(pngs),
        },
        "red_family_colors": colors,
        "declared_attributes": sorted(attrs),
        "theme_items": theme_items,
        "badge_shape_candidates": shapes,
        "indexed_png_candidates": pngs,
    }
    output.mkdir(parents=True, exist_ok=True)
    (output / "theme-probe.json").write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    summary = result["summary"]
    lines = [
        "TikTok accent resource probe — READ ONLY",
        "No APK or decoded resource was modified.",
        "",
        *[f"{key}: {value}" for key, value in summary.items()],
        "",
        "Review theme_items for semantic style -> attribute chains.",
        "Review badge_shape_candidates and indexed_png_candidates separately from theme tokens.",
        "A candidate is not automatically safe to recolor; confirm its UI role and version fingerprint.",
    ]
    (output / "README.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("decoded_root", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    result = run(args.decoded_root, args.output)
    print(json.dumps(result["summary"], indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
