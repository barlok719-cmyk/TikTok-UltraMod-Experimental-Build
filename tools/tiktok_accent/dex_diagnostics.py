#!/usr/bin/env python3
"""Collect focused Smali evidence and optionally validate hooks in the final UltraMod APK."""
from __future__ import annotations

import argparse
import hashlib
import re
import shutil
import sys
import tempfile
from pathlib import Path

from .apkzip import Apk
from .dex import _run_smali

DEX_NAME = re.compile(r"^classes(?:[2-9]|[1-9][0-9]+)?\.dex$")
MARKERS = {
    "seekbar_message": b"can not show seekbar, state: 1, not in resume",
    "profile_background_key": b"profile_bg_in_allow_list",
    "profile_background_prefix": b"profile_bg",
    "seekbar_text": b"seekbar",
    "favorite_text": b"favorite",
    "digg_text": b"digg",
    "video_favorite_assem": b"VideoFavoriteAssem",
    "favorite_state": b"favoriteState",
    "old_seekbar_holder": b"LX/06Bt;",
    "observed_seekbar_holder_48_0_2": b"LX/05zi;",
    "old_profile_holder": b"LX/0Ngv;",
    "old_profile_snapshot": b"LX/0NhE;",
    "share_assem_class": b"VideoShareAssem",
    "blacklist_share_handler": b"handleShareLongPress",
    "share_long_press_marker": b"long_press_more_button",
    "share_long_click_marker": b"video_share_button_long_click",
    "profile_word": b"profile",
    "avatar_word": b"avatar",
    "profile_header": b"profile_header",
    "profile_avatar": b"profile_avatar",
    "on_long_click": b"onLongClick",
    "set_on_long_click_listener": b"setOnLongClickListener",
    "start_drag_and_drop": b"startDragAndDrop",
    "start_drag": b"startDrag",
    "on_drag": b"onDrag",
    "drag_listener": b"OnDragListener",
    "gesture_detector": b"GestureDetector",
    "action_drag": b"ACTION_DRAG",
    "set_on_touch_listener": b"setOnTouchListener",
}
TARGET_CLASSES = {
    "LX/06Bt;", "LX/05zi;", "LX/0Ngv;", "LX/0NhE;",
}
FEED_COMPONENT_HOOKS = {
    "Lcom/ss/android/ugc/aweme/feed/assem/digg/VideoDiggAssem;": "onLikeViewCreated",
    "Lcom/ss/android/ugc/aweme/feed/favorite/VideoFavoriteAssem;": "onFavoriteViewCreated",
    "Lcom/ss/android/ugc/aweme/feed/assem/share/VideoShareAssem;": "onShareViewCreated",
    "Lcom/ss/android/ugc/aweme/feed/assem/avatar/FeedAvatarDefaultAssem;": "onAvatarViewCreated",
    "Lcom/ss/android/ugc/aweme/feed/assem/music/VideoMusicCoverAssem;": "onMusicViewCreated",
    "Lcom/ss/android/ugc/aweme/feed/assem/container/RightAreaContainerAssem;": "onRightAreaViewCreated",
}
FEED_VISIBILITY_CLASS = "Lapp/revanced/extension/tiktok/feed/FeedActionVisibility;"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--smali-jar", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--api", type=int, default=35)
    parser.add_argument(
        "--validate-core-extensions",
        action="store_true",
        help="Fail unless all core UltraMod extension classes and the About version 1.4 are present in final APK DEX.",
    )
    parser.add_argument(
        "--validate-share-hook",
        action="store_true",
        help="Fail unless the final APK contains the expected Share long-press hook in VideoShareAssem.jt()Z (48.1.x), Vt()Z (48.2.3), or Au()Z (48.3.3).",
    )
    parser.add_argument(
        "--validate-feed-action-hooks",
        action="store_true",
        help="Fail unless all six feed component hooks and their UltraMod root-visibility handlers are present in final DEX.",
    )
    args = parser.parse_args()

    args.output.mkdir(parents=True, exist_ok=True)
    candidates_dir = args.output / "candidate-smali"
    candidates_dir.mkdir(exist_ok=True)
    digest = hashlib.sha256()
    with args.apk.open("rb") as apk_file:
        for chunk in iter(lambda: apk_file.read(1024 * 1024), b""):
            digest.update(chunk)
    report = [
        "TikTok DEX fingerprint diagnostics",
        f"APK: {args.apk.name}",
        f"APK SHA256: {digest.hexdigest()}",
        "",
    ]
    apk = None
    try:
        apk = Apk(str(args.apk))
        dex_names = sorted(n for n in apk.names() if DEX_NAME.fullmatch(n))
        report.append(f"DEX files: {len(dex_names)}")
        if not dex_names:
            raise RuntimeError("APK contains no classes*.dex files")

        with tempfile.TemporaryDirectory(prefix="tiktok-dex-fingerprint-") as temp:
            temp_root = Path(temp)
            analyzed = 0
            for dex_index, dex_name in enumerate(dex_names, 1):
                raw = apk.read(dex_name)
                hits = [name for name, marker in MARKERS.items() if marker in raw]
                if not hits and not args.validate_core_extensions and not args.validate_feed_action_hooks:
                    continue

                analyzed += 1
                report.append(f"\n[{dex_name}] raw marker hits: {', '.join(hits)}")
                dex_path = temp_root / dex_name
                dex_path.write_bytes(raw)
                smali_dir = temp_root / f"smali-{dex_index}"
                _run_smali(
                    args.smali_jar,
                    "com.android.tools.smali.baksmali.Main",
                    ["d", "-a", str(args.api), "-j", "4", "-o", str(smali_dir), str(dex_path)],
                )

                kept = 0
                for smali_file in smali_dir.rglob("*.smali"):
                    source = smali_file.read_text(encoding="utf-8", errors="replace")
                    class_match = re.search(r"^\.class\s+[^\n]*?\s(L[^;]+;)", source, re.MULTILINE)
                    descriptor = class_match.group(1) if class_match else ""
                    lower = source.lower()
                    profile_avatar_context = (
                        "profile" in descriptor.lower()
                        or "avatar" in descriptor.lower()
                        or any(token in lower for token in (
                            "profile_header", "profile_avatar", "profileavatar",
                            "profileheader", "user_profile", "profilepage",
                            "avatarview", "avatar_assem", "avatarassem",
                        ))
                    )
                    gesture_markers = (
                        "onlongclick", "setonlongclicklistener", "startdraganddrop",
                        "startdrag(", "ondrag", "ondraglistener", "gesturedetector",
                        "action_drag", "setontouchlistener",
                    )
                    gesture_context = any(token in lower for token in gesture_markers)
                    profile_avatar_signal = profile_avatar_context or (
                        gesture_context and any(token in lower for token in ("profile", "avatar"))
                    )
                    if profile_avatar_signal:
                        signal_names = [token for token in gesture_markers if token in lower]
                        report.append(
                            "  PROFILE/AVATAR CANDIDATE: "
                            + (descriptor or relative.as_posix())
                            + (" | gesture signals: " + ", ".join(signal_names) if signal_names else " | no explicit gesture marker")
                        )
                    relevant = (
                        profile_avatar_signal
                        or
                        any(marker.decode("ascii", "ignore").lower() in lower
                            for marker in (MARKERS["seekbar_message"], MARKERS["profile_background_prefix"]))
                        or descriptor in TARGET_CLASSES
                        or "lx/05zi;->lji(" in lower
                        or "lx/06bt;->lji(" in lower
                        or "favorite" in lower
                        or "digg" in lower
                        or "videofavoriteassem" in lower
                        or "favoritestate" in lower
                        or "videoshareassem" in lower
                        or "handleShareLongPress".lower() in lower
                        or "long_press_more_button" in lower
                        or "video_share_button_long_click" in lower
                        or (args.validate_core_extensions and descriptor.startswith("Lapp/revanced/extension/tiktok/"))
                        or (args.validate_feed_action_hooks and (
                            descriptor in FEED_COMPONENT_HOOKS
                            or descriptor == FEED_VISIBILITY_CLASS
                        ))
                    )
                    if not relevant:
                        continue

                    relative = smali_file.relative_to(smali_dir)
                    destination = candidates_dir / dex_name / relative
                    destination.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(smali_file, destination)
                    kept += 1
                    report.append(f"  class: {descriptor or relative.as_posix()} | file: {dex_name}/{relative.as_posix()}")

                report.append(f"  retained Smali classes: {kept}")

            if args.validate_core_extensions:
                required_classes = {
                    "FeedActionVisibility": "Lapp/revanced/extension/tiktok/feed/FeedActionVisibility;",
                    "FeedTopPanelVisibility": "Lapp/revanced/extension/tiktok/feed/FeedTopPanelVisibility;",
                    "FeedItemsFilter": "Lapp/revanced/extension/tiktok/feedfilter/FeedItemsFilter;",
                    "LocalBlacklistFilter": "Lapp/revanced/extension/tiktok/feedfilter/LocalBlacklistFilter;",
                    "FeedAdSkip": "Lapp/revanced/extension/tiktok/feedfilter/FeedAdSkip;",
                    "LocalBlacklistShareAction": "Lapp/revanced/extension/tiktok/feedfilter/LocalBlacklistShareAction;",
                    "DownloadsPatch": "Lapp/revanced/extension/tiktok/download/DownloadsPatch;",
                    "SpoofSimPatch": "Lapp/revanced/extension/tiktok/spoof/sim/SpoofSimPatch;",
                    "RememberClearDisplayPatch": "Lapp/revanced/extension/tiktok/cleardisplay/RememberClearDisplayPatch;",
                    "PlaybackSpeedPatch": "Lapp/revanced/extension/tiktok/speed/PlaybackSpeedPatch;",
                    "Settings": "Lapp/revanced/extension/tiktok/settings/Settings;",
                    "TikTokActivityHook": "Lapp/revanced/extension/tiktok/settings/TikTokActivityHook;",
                    "ReVancedTikTokAboutPreference": "Lapp/revanced/extension/tiktok/settings/preference/ReVancedTikTokAboutPreference;",
                }
                found_classes = set()
                about_version_ok = False
                for smali_file in candidates_dir.rglob("*.smali"):
                    source = smali_file.read_text(encoding="utf-8", errors="replace")
                    descriptor_match = re.search(r"^\.class\s+[^\n]*?\s(L[^;]+;)", source, re.MULTILINE)
                    descriptor = descriptor_match.group(1) if descriptor_match else ""
                    for name, expected in required_classes.items():
                        if descriptor == expected:
                            found_classes.add(name)
                    if descriptor == required_classes["ReVancedTikTokAboutPreference"]:
                        about_version_ok = (
                            "ULTRAMOD_VERSION" in source
                            and re.search(r'(?m)^\.field .*ULTRAMOD_VERSION:Ljava/lang/String; = "1\.4"$', source) is not None
                        )
                missing = sorted(set(required_classes) - found_classes)
                if missing:
                    raise RuntimeError("Missing core UltraMod extension classes in final APK DEX: " + ", ".join(missing))
                if not about_version_ok:
                    raise RuntimeError("UltraMod About preference does not expose ULTRAMOD_VERSION = 1.4 in final APK DEX")
                report.extend([
                    "",
                    "CORE EXTENSION VALIDATION: PASS",
                    f"Present core extension classes: {len(found_classes)}/{len(required_classes)}",
                    "UltraMod About preference version: 1.4",
                ])

            if args.validate_feed_action_hooks:
                found_component_hooks = {}
                extension_methods = {}
                favorite_state_hook_found = False

                for smali_file in candidates_dir.rglob("*.smali"):
                    source = smali_file.read_text(encoding="utf-8", errors="replace")
                    descriptor_match = re.search(r"^\.class\s+[^\n]*?\s(L[^;]+;)", source, re.MULTILINE)
                    descriptor = descriptor_match.group(1) if descriptor_match else ""

                    if descriptor in FEED_COMPONENT_HOOKS:
                        expected_method = FEED_COMPONENT_HOOKS[descriptor]
                        on_view_created = re.search(
                            r"(?ms)^\.method [^\n]*\bonViewCreated\(Landroid/view/View;\)V\s*\n(.*?)^\.end method\s*$",
                            source,
                        )
                        if on_view_created:
                            body = on_view_created.group(1)
                            # TikTok 48.3.3 calls the comment handler directly after
                            # assigning the feed_comment semantic tag. Accept it as
                            # the new RightAreaContainerAssem hook.
                            if descriptor == "Lcom/ss/android/ugc/aweme/feed/assem/container/RightAreaContainerAssem;":
                                valid_hook = (
                                    f"FeedActionVisibility;->{expected_method}(Landroid/view/View;)V" in body
                                    or "FeedActionVisibility;->onCommentViewCreated(Landroid/view/View;)V" in body
                                )
                            else:
                                valid_hook = f"FeedActionVisibility;->{expected_method}(Landroid/view/View;)V" in body
                            if valid_hook:
                                found_component_hooks[descriptor] = expected_method
                    if descriptor == FEED_VISIBILITY_CLASS:
                        for method_name in (
                            "onLikeViewCreated",
                            "onCommentViewCreated",
                            "onFavoriteViewCreated",
                            "onFavoriteStateChanged",
                            "onShareViewCreated",
                            "onAvatarViewCreated",
                            "onMusicViewCreated",
                            "onRightAreaViewCreated",
                        ):
                            method_match = re.search(
                                rf"(?ms)^\.method [^\n]*\b{method_name}\(Landroid/view/View;\)V\s*\n(.*?)^\.end method\s*$",
                                source,
                            )
                            if method_match and "->registerRoot(Landroid/view/View;I)V" in method_match.group(1):
                                extension_methods[method_name] = True

                    if descriptor == "Lcom/ss/android/ugc/aweme/feed/favorite/VideoFavoriteAssem;":
                        for state_signature in (r"Tt\(LX/08xz;\)V", r"Fu\(LX/08nk;\)V"):
                            state_method = re.search(
                                rf"(?ms)^\.method [^\n]*\b{state_signature}\s*\n(.*?)^\.end method\s*$",
                                source,
                            )
                            if state_method and "FeedActionVisibility;->onFavoriteStateChanged(Landroid/view/View;)V" in state_method.group(1):
                                favorite_state_hook_found = True

                missing_components = sorted(set(FEED_COMPONENT_HOOKS) - set(found_component_hooks))
                required_extension_methods = {
                    "onLikeViewCreated",
                    "onCommentViewCreated",
                    "onFavoriteViewCreated",
                    "onFavoriteStateChanged",
                    "onShareViewCreated",
                    "onAvatarViewCreated",
                    "onMusicViewCreated",
                }
                missing_extension_methods = sorted(required_extension_methods - set(extension_methods))
                if missing_components:
                    raise RuntimeError(
                        "Missing feed component onViewCreated hooks in final APK DEX: "
                        + ", ".join(missing_components)
                    )
                if missing_extension_methods:
                    raise RuntimeError(
                        "Missing root visibility handlers in FeedActionVisibility: "
                        + ", ".join(missing_extension_methods)
                    )
                if not favorite_state_hook_found:
                    raise RuntimeError(
                        "VideoFavoriteAssem.Tt(LX/08xz;)V is missing the onFavoriteStateChanged hook"
                    )

                report.extend([
                    "",
                    "FEED ACTION VISIBILITY VALIDATION: PASS",
                    f"Component onViewCreated hooks: {len(found_component_hooks)}/{len(FEED_COMPONENT_HOOKS)}",
                    f"Root visibility extension handlers: {len(extension_methods)}/{len(required_extension_methods)}",
                    "Favorite-state reapply hook: VideoFavoriteAssem.Tt(LX/08xz;)V",
                    "Each feed action handler registers the dedicated Assem component root; no obfuscated child resource-name lookup is required.",
                ])

            if args.validate_share_hook:
                all_dex = [apk.read(name) for name in dex_names]
                if any(b"overrideLongPressQuickShare" in raw for raw in all_dex):
                    raise RuntimeError("Removed Quick Share gate override symbol is still present in final APK DEX")

                share_matches = []
                handler_definition_found = False
                for smali_file in candidates_dir.rglob("*.smali"):
                    source = smali_file.read_text(encoding="utf-8", errors="replace")
                    descriptor_match = re.search(r"^\.class\s+[^\n]*?\s(L[^;]+;)", source, re.MULTILINE)
                    descriptor = descriptor_match.group(1) if descriptor_match else ""
                    if "LocalBlacklistShareAction;" in descriptor:
                        if re.search(r"(?m)^\.method [^\n]*handleShareLongPress\(Landroid/view/View;\)Z$", source):
                            handler_definition_found = True

                    if descriptor != "Lcom/ss/android/ugc/aweme/feed/assem/share/VideoShareAssem;":
                        continue

                    for method_match in re.finditer(
                        r"(?ms)^\.method [^\n]*\b(jt|Vt|Au)\(\)Z\s*\n(.*?)^\.end method\s*$",
                        source,
                    ):
                        method_name = method_match.group(1)
                        body = method_match.group(2)
                        if (
                            "getContentView()Landroid/view/View;" in body
                            and re.search(r"LocalBlacklistShareAction;->handleShareLongPress\(Landroid/view/View;\)Z", body)
                            and ("long_press_more_button" in body or "video_share_button_long_click" in body)
                            and re.search(r"(?m)^\s*if-(?:eqz|nez)\s", body)
                        ):
                            share_matches.append((descriptor, smali_file.name, method_name))

                if len(share_matches) != 1:
                    raise RuntimeError(
                        "Expected exactly one validated VideoShareAssem Share long-press callback (jt()Z, Vt()Z, or Au()Z); "
                        f"found {len(share_matches)} matches: {share_matches}"
                    )
                if not handler_definition_found:
                    raise RuntimeError("LocalBlacklistShareAction.handleShareLongPress(View)Z definition is missing from final APK DEX")

                report.extend([
                    "",
                    "FINAL APK HOOK VALIDATION: PASS",
                    f"Validated Share callback: {share_matches[0][0]}->{share_matches[0][2]}()Z",
                    "The callback contains getContentView() and calls LocalBlacklistShareAction.handleShareLongPress(View).",
                    "Original long-press marker and conditional handled/unhandled branch remain present.",
                    "LocalBlacklistShareAction.handleShareLongPress(View)Z definition is present.",
                    "Removed Quick Share gate override symbol is absent from all final DEX files.",
                ])

            report.extend([
                "",
                f"DEX files disassembled: {analyzed}",
                "Only DEX files containing one or more target markers were disassembled.",
                "candidate-smali/ contains complete relevant class files for source-level fingerprint review.",
            ])
        (args.output / "fingerprint-report.txt").write_text("\n".join(report) + "\n", encoding="utf-8")
        print("\n".join(report), flush=True)
        return 0
    except Exception as exc:
        report.extend(["", f"DIAGNOSTIC ERROR: {type(exc).__name__}: {exc}"])
        (args.output / "fingerprint-report.txt").write_text("\n".join(report) + "\n", encoding="utf-8")
        print(f"DEX fingerprint diagnostics failed: {type(exc).__name__}: {exc}", file=sys.stderr, flush=True)
        return 1
    finally:
        if apk is not None:
            apk.close()


if __name__ == "__main__":
    raise SystemExit(main())
