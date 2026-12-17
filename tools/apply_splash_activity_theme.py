#!/usr/bin/env python3
"""Patch TikTok 48.2.3's actual adaptive launcher icon and raster fallbacks.

The manifest points to @mipmap/c. On Android 8+ this resolves to an adaptive-icon
XML whose foreground is a separate drawable. TikTok's resources are obfuscated
inside the APK, so targets are resolved from resources.arsc rather than ZIP names.
Any missing/ambiguous target is fatal: never report a successful no-op.
"""
from __future__ import annotations

import hashlib
import io
import shutil
import struct
import subprocess
import sys
import zipfile
from pathlib import Path

from PIL import Image


def u16(data: bytes, offset: int) -> int:
    return struct.unpack_from("<H", data, offset)[0]


def u32(data: bytes, offset: int) -> int:
    return struct.unpack_from("<I", data, offset)[0]


def chunks(data: bytes, start: int, end: int):
    pos = start
    while pos + 8 <= end:
        kind, header_size, size = u16(data, pos), u16(data, pos + 2), u32(data, pos + 4)
        if size < 8 or pos + size > end:
            break
        yield pos, kind, header_size, size
        pos += size


def string_pool(data: bytes, offset: int) -> list[str]:
    header_size = u16(data, offset + 2)
    count = u32(data, offset + 8)
    flags = u32(data, offset + 16)
    strings_start = u32(data, offset + 20)
    utf8 = bool(flags & 0x100)
    offsets = [u32(data, offset + header_size + i * 4) for i in range(count)]
    values: list[str] = []

    def length8(pos: int):
        first = data[pos]
        return (((first & 0x7F) << 8) | data[pos + 1], pos + 2) if first & 0x80 else (first, pos + 1)

    def length16(pos: int):
        first = u16(data, pos)
        return (((first & 0x7FFF) << 16) | u16(data, pos + 2), pos + 4) if first & 0x8000 else (first, pos + 2)

    for relative in offsets:
        pos = offset + strings_start + relative
        if utf8:
            _, pos = length8(pos)
            length, pos = length8(pos)
            value = data[pos:pos + length].decode("utf-8", "replace")
        else:
            length, pos = length16(pos)
            value = data[pos:pos + length * 2].decode("utf-16le", "replace")
        values.append(value)
    return values


def resolve_resources(apk: zipfile.ZipFile):
    resources = apk.read("resources.arsc")
    apk_names = set(apk.namelist())
    global_strings: list[str] = []
    found: dict[tuple[str, str], list[tuple[int, str]]] = {
        ("mipmap", "c"): [],
        ("drawable", "splash"): [],
    }

    for package_pos, kind, header_size, package_size in chunks(resources, 12, len(resources)):
        if kind == 1:
            global_strings = string_pool(resources, package_pos)
            continue
        if kind != 0x0200:
            continue

        package_id = u32(resources, package_pos + 8)
        if package_id != 0x7F:
            continue
        type_strings = string_pool(resources, package_pos + u32(resources, package_pos + 268))
        key_strings = string_pool(resources, package_pos + u32(resources, package_pos + 276))
        type_id_offset = u32(resources, package_pos + 284) if header_size >= 288 else 0

        for type_pos, type_kind, type_header, type_size in chunks(
            resources, package_pos + header_size, package_pos + package_size
        ):
            if type_kind != 0x0201:
                continue
            type_id = resources[type_pos + 8]
            type_index = type_id - 1 + type_id_offset
            type_name = type_strings[type_index] if type_index < len(type_strings) else ""
            entry_count = u32(resources, type_pos + 12)
            entries_start = u32(resources, type_pos + 16)

            for entry_index in range(entry_count):
                relative = u32(resources, type_pos + type_header + entry_index * 4)
                if relative == 0xFFFFFFFF:
                    continue
                entry_pos = type_pos + entries_start + relative
                entry_size = u16(resources, entry_pos)
                flags = u16(resources, entry_pos + 2)
                key_index = u32(resources, entry_pos + 4)
                key_name = key_strings[key_index] if key_index < len(key_strings) else ""
                key = (type_name, key_name)
                if key not in found or (flags & 1):
                    continue

                value_pos = entry_pos + entry_size
                if resources[value_pos + 3] != 3:
                    continue
                string_index = u32(resources, value_pos + 4)
                if string_index >= len(global_strings):
                    continue
                path = global_strings[string_index]
                if path not in apk_names:
                    continue

                resource_id = (
                    (package_id << 24)
                    | ((type_id + type_id_offset) << 16)
                    | entry_index
                )
                found[key].append((resource_id, path))

    adaptive = [(rid, path) for rid, path in found[("mipmap", "c")] if path.endswith(".xml")]
    raster = [(rid, path) for rid, path in found[("mipmap", "c")] if path.lower().endswith((".png", ".webp"))]
    splash = found[("drawable", "splash")]

    if len(adaptive) != 1:
        raise RuntimeError(f"Expected one @mipmap/c adaptive-icon XML; found {adaptive}")
    if not raster:
        raise RuntimeError(f"No raster fallback variants found for @mipmap/c: {found[('mipmap', 'c')]}")
    if len(splash) != 1 or not splash[0][1].lower().endswith(".png"):
        raise RuntimeError(f"Expected one PNG for @drawable/splash; found {splash}")

    return adaptive[0], raster, splash[0]


def patch_adaptive_icon(data: bytes, splash_resource_id: int) -> bytes:
    patched = bytearray(data)
    strings: list[str] = []
    foreground_count = 0
    patched_count = 0

    for pos, kind, header_size, size in chunks(data, 8, len(data)):
        if kind == 0x0001:
            strings = string_pool(data, pos)
        elif kind == 0x0102:
            name_index = u32(data, pos + 20)
            tag = strings[name_index] if name_index < len(strings) else ""
            if tag != "foreground":
                continue
            attribute_start = u16(data, pos + 24)
            attribute_size = u16(data, pos + 26)
            attribute_count = u16(data, pos + 28)
            foreground_count += 1
            for index in range(attribute_count):
                attr = pos + 16 + attribute_start + index * attribute_size
                attr_name_index = u32(data, attr + 4)
                attr_name = strings[attr_name_index] if attr_name_index < len(strings) else ""
                value_type = data[attr + 15]
                if attr_name == "drawable" and value_type == 0x01:
                    struct.pack_into("<I", patched, attr + 16, splash_resource_id)
                    patched_count += 1

    if foreground_count != 1 or patched_count != 1:
        raise RuntimeError(
            f"Adaptive icon XML shape changed: foreground tags={foreground_count}, "
            f"drawable references patched={patched_count}"
        )
    return bytes(patched)


def resized_icon(icon_path: Path, original: bytes, target_path: str) -> bytes:
    source = Image.open(icon_path).convert("RGBA")
    with Image.open(io.BytesIO(original)) as existing:
        size = existing.size
    image = source.resize(size, Image.Resampling.LANCZOS)
    output = io.BytesIO()
    if target_path.lower().endswith(".webp"):
        image.save(output, format="WEBP", quality=95, method=6)
    else:
        image.save(output, format="PNG", optimize=True)
    return output.getvalue()


def payloads(apk: zipfile.ZipFile) -> dict[str, str]:
    return {
        name: hashlib.sha256(apk.read(name)).hexdigest()
        for name in apk.namelist()
        if name.startswith("classes") and name.endswith(".dex")
        or name.startswith("lib/") and name.endswith(".so")
    }


def main() -> int:
    if len(sys.argv) != 5:
        print(
            "usage: apply_splash_activity_theme.py <merged.apk> <icon.png> <APKEditor.jar> <out.apk>",
            file=sys.stderr,
        )
        return 2

    merged, icon, out_apk = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[4])
    if not merged.is_file() or not icon.is_file():
        raise FileNotFoundError(f"APK or UltraMod icon missing: apk={merged}, icon={icon}")

    with Image.open(icon) as image:
        if image.width != image.height or image.width < 180:
            raise RuntimeError(f"UltraMod launcher icon must be square and at least 180px: {image.size}")

    with zipfile.ZipFile(merged, "r") as source:
        before = payloads(source)
        adaptive, raster, splash = resolve_resources(source)
        adaptive_id, adaptive_path = adaptive
        splash_id, splash_path = splash
        adaptive_xml = patch_adaptive_icon(source.read(adaptive_path), splash_id)
        splash_png = icon.read_bytes()
        replacements: dict[str, bytes] = {
            adaptive_path: adaptive_xml,
            splash_path: splash_png,
        }
        for _, path in raster:
            replacements[path] = resized_icon(icon, source.read(path), path)

    stage = Path("splash-icon-stage")
    if stage.exists():
        shutil.rmtree(stage)
    stage.mkdir(parents=True)
    for path, data in replacements.items():
        destination = stage / path
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(data)

    shutil.copyfile(merged, out_apk)
    subprocess.check_call(
        ["zip", "-q", "-X", str(out_apk.resolve()), *replacements.keys()],
        cwd=str(stage.resolve()),
    )

    with zipfile.ZipFile(out_apk, "r") as result:
        after = payloads(result)
        if before != after:
            raise RuntimeError("DEX/native payload changed during launcher-icon injection")
        for path, expected in replacements.items():
            if result.read(path) != expected:
                raise RuntimeError(f"Launcher icon injection verification failed: {path}")
        verify_xml = result.read(adaptive_path)
        if struct.pack("<I", splash_id) not in verify_xml:
            raise RuntimeError("Adaptive icon foreground does not reference drawable/splash")

    print("OK: TikTok 48.2.3 launcher/system splash icon patched:")
    print(f"  adaptive icon: @mipmap/c -> {adaptive_path}")
    print(f"  foreground: @drawable/splash (resource 0x{splash_id:08x}) -> {splash_path}")
    print(f"  raster fallback variants: {len(raster)}")
    print(f"  DEX/native payloads unchanged: {len(before)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
