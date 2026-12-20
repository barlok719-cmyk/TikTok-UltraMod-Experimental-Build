#!/usr/bin/env python3
"""Replace TikTok 48.2.3's bitmap referenced by drawable/splash_bg_normal.

The app icon and the commercial splash-ad drawables are separate resources.
This helper follows splash_bg_normal to its bitmap resource and patches only
that bitmap, preserving its original intrinsic dimensions and all DEX/native
payloads. It fails if the resource relationship is ambiguous or has changed.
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

from PIL import Image, ImageOps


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


def resource_files(apk: zipfile.ZipFile) -> dict[tuple[str, str], list[tuple[int, str]]]:
    resources = apk.read("resources.arsc")
    apk_names = set(apk.namelist())
    global_strings: list[str] = []
    found: dict[tuple[str, str], list[tuple[int, str]]] = {
        ("drawable", "splash_bg_normal"): [],
        ("drawable", "c54"): [],
    }

    for package_pos, kind, header_size, package_size in chunks(resources, 12, len(resources)):
        if kind == 1:
            global_strings = string_pool(resources, package_pos)
            continue
        if kind != 0x0200 or u32(resources, package_pos + 8) != 0x7F:
            continue

        type_strings = string_pool(resources, package_pos + u32(resources, package_pos + 268))
        key_strings = string_pool(resources, package_pos + u32(resources, package_pos + 276))
        type_id_offset = u32(resources, package_pos + 284) if header_size >= 288 else 0

        for type_pos, type_kind, type_header, _ in chunks(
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
                    (0x7F << 24)
                    | ((type_id + type_id_offset) << 16)
                    | entry_index
                )
                found[key].append((resource_id, path))

    return found


def xml_string_pool(data: bytes) -> list[str]:
    if len(data) < 8 or u16(data, 0) != 0x0003:
        raise RuntimeError("drawable/splash_bg_normal is not compiled Android XML")
    for pos, kind, _, size in chunks(data, 8, len(data)):
        if kind == 0x0001:
            return string_pool(data, pos)
    raise RuntimeError("No string pool found in drawable/splash_bg_normal XML")


def payloads(apk: zipfile.ZipFile) -> dict[str, str]:
    return {
        name: hashlib.sha256(apk.read(name)).hexdigest()
        for name in apk.namelist()
        if (name.startswith("classes") and name.endswith(".dex"))
        or (name.startswith("lib/") and name.endswith(".so"))
    }


def normalized_image(source_path: Path, original: bytes) -> bytes:
    with Image.open(io.BytesIO(original)) as existing:
        target_size = existing.size
        target_format = existing.format or "PNG"

    source = Image.open(source_path).convert("RGBA")
    fitted = ImageOps.contain(source, target_size, method=Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", target_size, (0, 0, 0, 255))
    canvas.alpha_composite(
        fitted,
        ((target_size[0] - fitted.width) // 2, (target_size[1] - fitted.height) // 2),
    )

    output = io.BytesIO()
    if target_format == "WEBP":
        canvas.save(output, format="WEBP", quality=95, method=6)
    else:
        canvas.save(output, format="PNG", optimize=True)
    return output.getvalue()


def main() -> int:
    if len(sys.argv) != 4:
        print(
            "usage: patch_splash_bg_normal.py <merged.apk> <portrait-logo.png> <out.apk>",
            file=sys.stderr,
        )
        return 2

    merged, source, out_apk = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
    if not merged.is_file() or not source.is_file():
        raise FileNotFoundError(f"APK or portrait logo missing: apk={merged}, logo={source}")

    with Image.open(source) as image:
        if image.width < 180 or image.height < 320 or image.height <= image.width:
            raise RuntimeError(f"Expected a portrait UltraMod splash image, got {image.size}")

    with zipfile.ZipFile(merged, "r") as apk:
        before = payloads(apk)
        resources = resource_files(apk)
        bg_entries = resources[("drawable", "splash_bg_normal")]
        logo_entries = resources[("drawable", "c54")]
        if len(bg_entries) != 1:
            raise RuntimeError(f"Expected one drawable/splash_bg_normal XML, found {bg_entries}")
        if len(logo_entries) != 1:
            raise RuntimeError(f"Expected one drawable/c54 bitmap, found {logo_entries}")

        bg_id, bg_path = bg_entries[0]
        logo_id, logo_path = logo_entries[0]
        bg_xml = apk.read(bg_path)
        strings = xml_string_pool(bg_xml)
        if "bitmap" not in strings:
            raise RuntimeError("splash_bg_normal XML no longer contains a bitmap element")
        if struct.pack("<I", logo_id) not in bg_xml:
            raise RuntimeError(
                f"splash_bg_normal ({bg_path}, 0x{bg_id:08x}) does not reference "
                f"drawable/c54 (0x{logo_id:08x})"
            )
        original_logo = apk.read(logo_path)
        replacement = normalized_image(source, original_logo)

    with Image.open(io.BytesIO(original_logo)) as original_image:
        original_size = original_image.size
    with Image.open(io.BytesIO(replacement)) as replacement_image:
        replacement_size = replacement_image.size

    stage = Path("splash-bg-normal-stage")
    if stage.exists():
        shutil.rmtree(stage)
    target = stage / logo_path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(replacement)

    shutil.copyfile(merged, out_apk)
    subprocess.check_call(
        ["zip", "-q", "-X", str(out_apk.resolve()), logo_path],
        cwd=str(stage.resolve()),
    )

    with zipfile.ZipFile(out_apk, "r") as result:
        after = payloads(result)
        if before != after:
            raise RuntimeError("DEX/native payload changed while patching splash_bg_normal bitmap")
        if result.read(logo_path) != replacement:
            raise RuntimeError("Final splash_bg_normal bitmap does not match normalized UltraMod image")
        if struct.pack("<I", logo_id) not in result.read(bg_path):
            raise RuntimeError("splash_bg_normal XML reference changed unexpectedly")

    normalized_path = Path("ultramod-splash-screen-normalized.png")
    normalized_path.write_bytes(replacement)
    diagnostics = Path("diagnostics")
    diagnostics.mkdir(exist_ok=True)
    (diagnostics / "splash-bg-normal-target-original.txt").write_text(logo_path + "\n")
    (diagnostics / "splash-bg-normal-resource-original.txt").write_text(
        f"drawable/splash_bg_normal=0x{bg_id:08x} -> {bg_path}\n"
        f"drawable/c54=0x{logo_id:08x} -> {logo_path}\n"
        f"original_dimensions={original_size[0]}x{original_size[1]}\n"
        f"patched_dimensions={replacement_size[0]}x{replacement_size[1]}\n"
        f"source_sha256={hashlib.sha256(source.read_bytes()).hexdigest()}\n"
        f"patched_sha256={hashlib.sha256(replacement).hexdigest()}\n"
    )
    (diagnostics / "splash-bg-normal-source-original.sha256").write_text(
        hashlib.sha256(source.read_bytes()).hexdigest() + "  " + source.name + "\n"
    )

    print("OK: actual splash_bg_normal bitmap replaced:")
    print(f"  splash_bg_normal: {bg_path} (0x{bg_id:08x})")
    print(f"  referenced bitmap: drawable/c54 -> {logo_path} (0x{logo_id:08x})")
    print(f"  dimensions preserved: {original_size[0]}x{original_size[1]}")
    print(f"  DEX/native payloads unchanged: {len(before)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
