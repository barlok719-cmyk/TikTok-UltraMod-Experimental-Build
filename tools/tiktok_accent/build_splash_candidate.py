#!/usr/bin/env python3
"""Build an isolated Android 12+ splash-theme candidate without replacing the known-good APK."""
from __future__ import annotations

import argparse
import hashlib
import os
import re
import shutil
import subprocess
import sys
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID = "{http://schemas.android.com/apk/res/android}"
STYLE_NAME = "UltraModSystemSplashTheme"
ALIAS_NAME = "com.ss.android.ugc.aweme.splash.SplashActivity"
TARGET_NAME = "com.ss.android.ugc.aweme.main.MainActivity"


def run(args: list[str]) -> None:
    print("+", " ".join(args), flush=True)
    subprocess.run(args, check=True)


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def zip_hashes(path: Path, pattern: re.Pattern[str]) -> dict[str, str]:
    with zipfile.ZipFile(path) as z:
        return {n: digest(z.read(n)) for n in z.namelist() if pattern.fullmatch(n)}


def parse_manifest(path: Path) -> tuple[ET.ElementTree, ET.Element, ET.Element]:
    tree = ET.parse(path)
    root = tree.getroot()
    app = root.find("application")
    if app is None:
        raise RuntimeError("Decoded manifest has no application element")
    aliases = [
        node for node in app.findall("activity-alias")
        if node.get(ANDROID + "name", "").endswith(".splash.SplashActivity")
        or node.get(ANDROID + "name", "") == ALIAS_NAME
    ]
    if len(aliases) != 1:
        raise RuntimeError(f"Expected exactly one SplashActivity alias, found {len(aliases)}")
    alias = aliases[0]
    target = alias.get(ANDROID + "targetActivity", "")
    if target not in (TARGET_NAME, ".main.MainActivity"):
        raise RuntimeError(f"Unexpected SplashActivity target: {target}")
    return tree, app, alias


def canonical_manifest_without_alias_theme(path: Path) -> bytes:
    tree, app, alias = parse_manifest(path)
    alias.attrib.pop(ANDROID + "theme", None)
    return ET.tostring(tree.getroot(), encoding="utf-8")


def add_theme(work: Path) -> dict[str, str]:
    manifest_path = work / "AndroidManifest.xml"
    tree, app, alias = parse_manifest(manifest_path)
    if alias.get(ANDROID + "theme"):
        raise RuntimeError("SplashActivity alias already has a theme; refusing to overwrite it")
    icon = app.get(ANDROID + "icon")
    round_icon = app.get(ANDROID + "roundIcon")
    app_theme = app.get(ANDROID + "theme")
    alias.set(ANDROID + "theme", "@style/" + STYLE_NAME)
    ET.register_namespace("android", "http://schemas.android.com/apk/res/android")
    tree.write(manifest_path, encoding="utf-8", xml_declaration=True)

    values = work / "res" / "values-v31"
    values.mkdir(parents=True, exist_ok=True)
    styles_path = values / "styles.xml"
    if styles_path.exists():
        text = styles_path.read_text(encoding="utf-8")
        if f'name="{STYLE_NAME}"' in text:
            raise RuntimeError(f"{STYLE_NAME} already exists; refusing to overwrite")
        root = ET.fromstring(text)
    else:
        root = ET.Element("resources")
    style = ET.SubElement(root, "style", {"name": STYLE_NAME, "parent": "@style/yp"})
    for name, value in (
        ("android:windowSplashScreenBackground", "#000000"),
        ("android:windowSplashScreenAnimatedIcon", "@drawable/ultramod_splash_icon"),
        ("android:windowSplashScreenIconBackgroundColor", "#000000"),
    ):
        item = ET.SubElement(style, "item", {"name": name})
        item.text = value
    ET.indent(root, space="    ")
    ET.ElementTree(root).write(styles_path, encoding="utf-8", xml_declaration=True)
    return {"application_icon": icon or "", "application_round_icon": round_icon or "",
            "application_theme": app_theme or "", "alias_target": alias.get(ANDROID + "targetActivity", "")}


def prepare_icon(source: Path, target: Path) -> None:
    from PIL import Image
    image = Image.open(source).convert("RGB")
    if image.width < 900 or image.height < 1500:
        raise RuntimeError(f"Unexpected UltraMod source dimensions: {image.width}x{image.height}")
    # The source artwork is portrait. Crop only its central neon U mark, excluding
    # the wordmark below; this is a separate system-splash graphic, not the app icon.
    crop = image.crop((60, 350, 880, 1170))
    crop = crop.resize((512, 512), Image.Resampling.LANCZOS)
    target.parent.mkdir(parents=True, exist_ok=True)
    crop.save(target, format="PNG", optimize=True)


def resource_snapshot(root: Path) -> dict[str, str]:
    base = root / "res"
    result = {}
    for path in sorted(base.rglob("*")):
        if path.is_file():
            rel = path.relative_to(root).as_posix()
            if rel in {
                "res/drawable-nodpi/ultramod_splash_icon.png",
                "res/drawable-xxhdpi/cfx.9.png",
                "res/drawable-xxhdpi/cfx.png",
                "res/values-v31/styles.xml",
            }:
                continue
            result[rel] = digest(path.read_bytes())
    return result


def move_cfx_out_of_ninepatch_mode(path: Path) -> tuple[Path, tuple[tuple[int, int], bytes]]:
    """Keep TikTok's full-screen cfx bitmap intact; its .9 suffix is a false NinePatch signal."""
    target = path.with_name("cfx.png")
    if target.exists():
        raise RuntimeError("Both cfx.9.png and cfx.png exist; refusing an ambiguous resource rename")
    before = image_pixels(path)
    if before[0][0] < 3 or before[0][1] < 3:
        raise RuntimeError(f"Unexpected cfx bitmap dimensions: {before[0]}")
    path.rename(target)
    print(
        "Renamed decoded drawable-xxhdpi/cfx.9.png to cfx.png "
        "without changing image pixels; this resource is a full-screen bitmap, not a NinePatch."
    )
    return target, before


def image_pixels(path: Path) -> tuple[tuple[int, int], bytes]:
    from PIL import Image
    with Image.open(path) as image:
        converted = image.convert("RGBA")
        return converted.size, converted.tobytes()


def main() -> int:
    p = argparse.ArgumentParser()
    p.add_argument("--input", required=True)
    p.add_argument("--output", required=True)
    p.add_argument("--source-image", required=True)
    p.add_argument("--apktool", required=True)
    p.add_argument("--apksigner", required=True)
    p.add_argument("--keystore", required=True)
    p.add_argument("--keystore-password", required=True)
    p.add_argument("--key-alias", required=True)
    p.add_argument("--work", required=True)
    args = p.parse_args()

    source_apk = Path(args.input)
    output_apk = Path(args.output)
    work = Path(args.work)
    source_image = Path(args.source_image)
    apktool = ["java", "-jar", args.apktool]
    if not source_apk.is_file() or not source_image.is_file():
        raise RuntimeError("Input APK or UltraMod splash source image is missing")
    shutil.rmtree(work, ignore_errors=True)
    work.mkdir(parents=True)
    decoded = work / "decoded"
    verify = work / "verify"
    unsigned = work / "candidate-unsigned.apk"
    run(apktool + ["d", "-f", "-s", "-o", str(decoded), str(source_apk)])
    manifest = decoded / "AndroidManifest.xml"
    before_manifest = canonical_manifest_without_alias_theme(manifest)
    before_dex = zip_hashes(source_apk, re.compile(r"classes(?:[0-9]+)?\.dex"))
    before_native = zip_hashes(source_apk, re.compile(r"lib/.+\.so"))
    before_resources = resource_snapshot(decoded)
    cfx_path = decoded / "res" / "drawable-xxhdpi" / "cfx.9.png"
    if not cfx_path.is_file():
        raise RuntimeError("Expected TikTok drawable-xxhdpi/cfx.9.png was not decoded")
    cfx_path, original_cfx_pixels = move_cfx_out_of_ninepatch_mode(cfx_path)
    original_values = add_theme(decoded)
    icon_path = decoded / "res" / "drawable-nodpi" / "ultramod_splash_icon.png"
    prepare_icon(source_image, icon_path)

    run(apktool + ["b", str(decoded), "-o", str(unsigned)])
    after_dex = zip_hashes(unsigned, re.compile(r"classes(?:[0-9]+)?\.dex"))
    after_native = zip_hashes(unsigned, re.compile(r"lib/.+\.so"))
    if before_dex != after_dex:
        raise RuntimeError("DEX payload changed during isolated splash build")
    if before_native != after_native:
        raise RuntimeError("Native library payload changed during isolated splash build")

    run(apktool + ["d", "-f", "-s", "-o", str(verify), str(unsigned)])
    if canonical_manifest_without_alias_theme(verify / "AndroidManifest.xml") != before_manifest:
        raise RuntimeError("Manifest changed outside the single SplashActivity alias theme attribute")
    _, app, alias = parse_manifest(verify / "AndroidManifest.xml")
    if app.get(ANDROID + "icon") != original_values["application_icon"]:
        raise RuntimeError("Application launcher icon changed")
    if app.get(ANDROID + "roundIcon") != original_values["application_round_icon"]:
        raise RuntimeError("Application round icon changed")
    if app.get(ANDROID + "theme") != original_values["application_theme"]:
        raise RuntimeError("Application-wide theme changed")
    if alias.get(ANDROID + "theme") != "@style/" + STYLE_NAME:
        raise RuntimeError("SplashActivity alias theme was not retained")
    if alias.get(ANDROID + "targetActivity") != original_values["alias_target"]:
        raise RuntimeError("SplashActivity target changed")
    verified_cfx = verify / "res" / "drawable-xxhdpi" / "cfx.png"
    obsolete_cfx = verify / "res" / "drawable-xxhdpi" / "cfx.9.png"
    if obsolete_cfx.exists() or not verified_cfx.is_file():
        raise RuntimeError("TikTok drawable/cfx did not rebuild as a regular PNG resource")
    if image_pixels(verified_cfx) != original_cfx_pixels:
        raise RuntimeError("TikTok drawable/cfx image pixels changed during the isolated resource rename")
    after_resources = resource_snapshot(verify)
    if before_resources != after_resources:
        changed = sorted(set(before_resources) | set(after_resources))
        changed = [x for x in changed if before_resources.get(x) != after_resources.get(x)]
        raise RuntimeError("Existing decoded resources changed during candidate build: " + ", ".join(changed[:30]))
    styles = (verify / "res" / "values-v31" / "styles.xml").read_text(encoding="utf-8")
    if STYLE_NAME not in styles or "windowSplashScreenAnimatedIcon" not in styles:
        raise RuntimeError("Android 12+ splash style is missing from rebuilt candidate")

    output_apk.parent.mkdir(parents=True, exist_ok=True)
    run([args.apksigner, "sign", "--ks", args.keystore,
         "--ks-pass", "pass:" + args.keystore_password,
         "--ks-key-alias", args.key_alias, "--out", str(output_apk), str(unsigned)])
    run([args.apksigner, "verify", "--verbose", str(output_apk)])
    if zip_hashes(output_apk, re.compile(r"classes(?:[0-9]+)?\.dex")) != before_dex:
        raise RuntimeError("Signed candidate DEX payload differs from known-good APK")
    print("PASS: isolated splash candidate built and signed.")
    print("PASS: every classes*.dex and native library is byte-identical.")
    print("PASS: all existing decoded resources except cfx.9.png are byte-identical.")
    print("PASS: drawable/cfx was rebuilt as a regular PNG with pixel-identical image content.")
    print("PASS: launcher icon, round icon, application theme and MainActivity target are unchanged.")
    print("PASS: only SplashActivity alias received the new API 31+ splash theme.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"ERROR: isolated splash candidate rejected: {exc}", file=sys.stderr)
        raise
