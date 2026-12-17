#!/usr/bin/env python3
"""Apply SplashActivity-only UltraMod splash theme. Does not touch DEX/native payloads."""
from __future__ import annotations

import hashlib
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path


def payloads(path: Path) -> dict[str, str]:
    with zipfile.ZipFile(path) as z:
        return {
            name: hashlib.sha256(z.read(name)).hexdigest()
            for name in z.namelist()
            if re.fullmatch(r"classes(?:[0-9]+)?\.dex", name)
            or (name.startswith("lib/") and name.endswith(".so"))
        }


def main() -> int:
    if len(sys.argv) != 5:
        print(
            "usage: apply_splash_activity_theme.py <merged.apk> <icon.png> <APKEditor.jar> <out.apk>",
            file=sys.stderr,
        )
        return 2

    merged = Path(sys.argv[1])
    icon = Path(sys.argv[2])  # kept for API compatibility; icon uses existing drawable/cfx
    apkeditor = Path(sys.argv[3])
    out_apk = Path(sys.argv[4])
    stage = Path("splash-theme-stage")
    if stage.exists():
        shutil.rmtree(stage)

    # Full decode is required so APKEditor allocates the new style in resources.arsc.
    # Partial (-t xml -dex) left UltraModSplashTheme unregistered and rebuild failed.
    subprocess.check_call(
        ["java", "-jar", str(apkeditor), "d", "-i", str(merged), "-o", str(stage), "-f"]
    )

    manifest_path = stage / "AndroidManifest.xml"
    android = "{http://schemas.android.com/apk/res/android}"
    ET.register_namespace("android", "http://schemas.android.com/apk/res/android")
    ET.register_namespace("tools", "http://schemas.android.com/tools")
    tree = ET.parse(manifest_path)
    root = tree.getroot()
    aliases = [
        node
        for node in root.iter("activity-alias")
        if node.get(android + "name", "").endswith(".SplashActivity")
        or node.get(android + "name", "") == "SplashActivity"
    ]
    if len(aliases) != 1:
        raise SystemExit(f"Expected exactly one SplashActivity alias; found {len(aliases)}")
    alias = aliases[0]
    alias.set(android + "theme", "@style/UltraModSplashTheme")
    manifest_path.write_bytes(ET.tostring(root, encoding="utf-8", xml_declaration=True))

    # Prefer injecting into an existing values XML so the style joins the package table.
    values_dir = stage / "res" / "values"
    values_dir.mkdir(parents=True, exist_ok=True)
    styles_path = values_dir / "ultramod_splash_theme.xml"
    if styles_path.exists():
        raise SystemExit(f"Refusing to overwrite existing style resource: {styles_path}")
    # Only reference already-injected drawable/cfx — no new drawable IDs required.
    styles_path.write_text(
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
        "<resources>\n"
        "    <style name=\"UltraModSplashTheme\" parent=\"@style/yl\">\n"
        "        <item name=\"android:windowBackground\">@drawable/cfx</item>\n"
        "        <item name=\"android:windowSplashScreenBackground\">#FF000000</item>\n"
        "        <item name=\"android:windowSplashScreenAnimatedIcon\">@drawable/cfx</item>\n"
        "        <item name=\"android:windowSplashScreenIconBackgroundColor\">#FF000000</item>\n"
        "    </style>\n"
        "</resources>\n",
        encoding="utf-8",
    )
    if alias.get(android + "theme") != "@style/UltraModSplashTheme":
        raise SystemExit("SplashActivity theme assignment did not persist")

    subprocess.check_call(
        ["java", "-jar", str(apkeditor), "b", "-i", str(stage), "-o", str(out_apk), "-f"]
    )
    if not out_apk.is_file() or out_apk.stat().st_size == 0:
        raise SystemExit("Splash theme rebuild produced no APK")

    before, after = payloads(merged), payloads(out_apk)
    if before != after:
        raise SystemExit("DEX/native payload changed during splash theme rebuild")
    with zipfile.ZipFile(out_apk) as z:
        names = set(z.namelist())
        if "resources.arsc" not in names or "AndroidManifest.xml" not in names:
            raise SystemExit("Rebuilt APK missing manifest or resources.arsc")
    print(
        f"OK: SplashActivity theme applied with full resource table registration; "
        f"{len(after)} DEX/native payloads unchanged"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
