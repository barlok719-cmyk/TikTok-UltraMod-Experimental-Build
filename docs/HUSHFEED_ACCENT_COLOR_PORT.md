# Hushfeed Accent Color port — TikTok UltraMod 1.2

Status: research and port design only. No production patch, APK, workflow or existing setting has been changed.

## Decision

Use Hushfeed's Accent color implementation as the reference implementation. Do not continue expanding the current global color scan as the primary route.

Primary source:
- Hushfeed: https://github.com/SysAdminDoc/HushFeed
- Patch: `patches/src/main/kotlin/app/morphe/patches/tiktok/misc/theme/AccentColorPatch.kt`
- Runtime: `extensions/tiktok/src/main/java/app/morphe/extension/tiktok/theme/AccentColors.java`, `AccentPick.java`, `ReactionPick.java`, `AmoledTheme.java`, `LynxAccent.java`

## What Hushfeed actually provides

The current Hushfeed source targets global TikTok 48.1.3 (not 48.1.2). Its Accent color feature is more than a build-time replacement:

1. At patch time it reads a version-specific semantic palette (TUX tokens), recolors the dark and light palette values, and generates additional theme styles/resources for later choices.
2. It injects runtime hooks into theme application paths so the selected palette styles are applied after TikTok builds a theme. The picker is read once per process; a new selection takes effect after app restart.
3. It adds in-app settings for TikTok red, blue, green, purple, orange, teal and a typed custom color.
4. It treats non-theme assets separately: feed like/save artwork, follow-plus icon and unread badges are recolored through resource/asset hooks. Warnings are intentionally excluded.
5. Lynx page text has its own targeted hook because those colors are not regular theme tokens.
6. It has build/version guards and refuses to patch when expected palette tokens or assets are missing.

Relevant source facts:
- Hushfeed README declares target 48.1.3 and the Accent color description, including in-app switching and separate Like/Save colors.
- `AccentColorPatch.kt` declares a 48.1.3 palette map and icon/badge maps. These are not safe to copy as 48.1.2 constants.
- `AmoledThemeSwitch.kt` provides shared hooks for `AppCompatActivity.setTheme`, `Resources.Theme.applyStyle`, `Context.setTheme`, theme wrappers and dialogs.
- `AccentPick.java` describes generated per-token/per-color styles and reads the saved selection once per process.
- `ReactionPick.java` handles pictures, Lottie animations, follow-plus and badge shapes separately from theme styles.

## UltraMod 1.2 current architecture

Branch: `ultramod/ui-experiments`

Existing build-time implementation:
- `tools/tiktok_accent/palette.py`: HSV family mapping from TikTok red, preserving alpha.
- `tools/tiktok_accent/accent.py`: typed resource-table and compiled-XML recoloring.
- `tools/tiktok_accent/apply.py`: APK resource pass and optional baked-to-original color map.
- `tools/tiktok_accent/dex.py`: rewrites only audited DEX color constants.
- TikTok-specific Java extension exists at `revanced-patches/extensions/tiktok/src/main/java/app/revanced/extension/tiktok`.
- Existing settings infrastructure includes `Settings.java`, `SettingsStatus.java`, `UltraModSettingsFragment.java` and `ExtensionPreferenceCategory.java`.

The current approach is build-time only. It does not provide a runtime color picker or a safe general theme hook. The JSON color map emitted by the resource pass is not currently a runtime theme engine.

## Compatibility findings for 48.1.2

- The existing UltraMod audit is based on the known-good 48.1.2 APK SHA-256: `76770f260ff7259e18d1c02f842ec63a163b503d2e920262ba79d0e0c7815ade`.
- Our earlier 48.1.2 style audit established that shared styles `y2`, `y3`, `y7` and `hm` are referenced outside the feed. They must not be globally modified to imitate feed-only theming.
- Our 48.1.2 attribute resolution identified `a15` as dark `ahf` / light `awr`, which matches Hushfeed's 48.1.3 UIShapePrimary pair. This is useful corroboration, not proof that the complete token map is identical.
- Hushfeed's 48.1.3 semantic token names, icon names and badge names must not be copied into 48.1.2 without verifying them against the exact 48.1.2 APK.
- Hushfeed's code uses Morphe APIs and package names; it cannot be dropped into the ReVanced extension unchanged. The design can be ported to our ReVanced bytecode/resource patcher and Java extension.

## Port plan — smallest safe sequence

### Phase A — version-specific resource fixture (no APK output)
1. Use the known-good 48.1.2 APK only.
2. Resolve semantic TUX token IDs and dark/light values for the 48.1.2 build.
3. Identify 48.1.2 feed reaction, follow-plus and unread-badge assets separately.
4. Add fixture-based tests that fail closed if a token or asset is missing or ambiguous.
5. Compare the current `tools/tiktok_accent` output against the Hushfeed-style semantic mapping. Keep the existing implementation as fallback until the new tests pass.

### Phase B — runtime picker
1. Add a small Java runtime class under the existing TikTok extension package to read the selected color from UltraMod settings.
2. Add a color preference to the existing UltraMod settings UI.
3. Generate per-preset theme styles/resources at patch time for 48.1.2 only.
4. Add narrow bytecode hooks around the theme lifecycle, adapted to the ReVanced patcher. Do not install broad global `setTextColor` or `setBackgroundColor` hooks.
5. Apply the selection after theme construction, with one consistent selection per process. A restart applies a new selection.
6. Keep warnings/danger tokens out of the accent map.

### Phase C — feed artwork and verification
1. Handle like/save art, follow plus and unread badges only after exact 48.1.2 asset mapping.
2. Keep reaction artwork logic separate from theme-token logic.
3. Add tests for dark mode, light mode, AMOLED, transparency, warning colors and missing-resource refusal.
4. Run one controlled experimental build from `ultramod/ui-experiments`; do not alter the known-good 1.2 APK or private repository.

## Current stop/go

GO: port the architecture and use Hushfeed as the reference.

STOP: do not copy Hushfeed's 48.1.3 constants, do not globally replace shared styles, do not add runtime hooks until 48.1.2 fingerprints and insertion points are proven.

No APK has been modified or built as part of this research.
