# TikTok 48.1.3 — UltraMod accent theme port

Date: 2026-12-09
Branch: `ultramod/48.1.3-port`
Base commit inspected: `c2dc689103b09b0f1e0b0436527f76eb80701277`
Status: compatibility confirmed; runtime theme port not yet implemented.

## 1. Exact source compatibility

The source APK used by UltraMod build #70 was verified in the GitHub Actions log:

- Package: `com.zhiliaoapp.musically`
- Version name: `48.1.3`
- Version code: `2024801030`
- Source APK SHA-256: `4836d67b9e7debea0fe4e760fbbb17e49059311eec3578ad05cb1984dd064a10`

This SHA-256 exactly matches the TikTok 48.1.3 APK declared by HushFeed v0.87.0 as its tested source. This allows the HushFeed 48.1.3 resource/fingerprint map to be treated as a verified reference for this source APK, not merely a same-version guess.

## 2. Verified HushFeed 48.1.3 semantic map

Source: https://github.com/SysAdminDoc/HushFeed
Reference implementation:
- `patches/src/main/kotlin/app/morphe/patches/tiktok/misc/theme/AccentColorPatch.kt`
- `patches/src/main/kotlin/app/morphe/patches/tiktok/misc/theme/AccentPick.kt`
- `patches/src/main/kotlin/app/morphe/patches/tiktok/misc/theme/AmoledThemeSwitch.kt`
- `extensions/tiktok/src/main/java/app/morphe/extension/tiktok/theme/AccentPick.java`
- `extensions/tiktok/src/main/java/app/morphe/extension/tiktok/theme/AmoledTheme.java`
- `extensions/tiktok/src/main/java/app/morphe/extension/tiktok/theme/ReactionPick.java`

### Semantic accent tokens

The HushFeed 48.1.3 token table maps semantic TUX names to dark/light palette attributes:

| Semantic token | Dark attribute | Light attribute |
|---|---|---|
| UIShapePrimary | ahf | awr |
| UIShapePrimary2 | ahg | aws |
| UIShapePrimary3 | ahh | awt |
| UIShapePrimary4 | ahi | awu |
| UIShapePrimary5 | ahj | awv |
| UITextPrimary | aj8 | ayj |
| UITextPrimaryDisplay | aj9 | ayk |

These seven tokens are the accent surface. `UIShapeDanger` is intentionally excluded. Some theme variants route primary/display text through `ea`, a green token, which must remain unchanged. The upstream fixture test verifies the semantic-token mapping, allowed palette values, and that danger tokens do not point at the recolored set.

### Non-theme assets

| Role | TikTok 48.1.3 resource |
|---|---|
| Follow-plus artwork | drawable `btg` |
| Inbox unread count pill | drawable `bv1` |
| Unread dot | drawable `bw7` |

These are separate from the seven semantic theme tokens. Do not recolor all red pixels or all badge-like shapes globally. Like/save artwork and their animations need their own verified resource map before being included.

## 3. What exists in UltraMod now

- `tools/tiktok_accent/palette.py`, `accent.py`, `apply.py`, and `dex.py` implement a build-time resource/compiled-XML/selected-DEX color transformation.
- `.github/workflows/tiktok-patcher.yml` exposes build-time accent inputs and runs the resource/DEX pass only when a non-original accent is selected.
- `Settings.java` currently has no persistent accent/theme setting.
- `SettingsStatus.java` has no theme-picker availability flag.
- `UltraModSettingsFragment.java` is a custom native settings UI; a new Appearance page can be added without replacing the existing settings shell.
- The current color resource analysis artifacts are diagnostic inventories, not a runtime theme engine.

Do not mistake the current build-time accent option for an in-app theme picker.

## 4. Port design

### Phase 1 — semantic palette picker

1. Add a persistent string setting for the selected accent (default: `original`).
2. Add an Appearance page to the existing UltraMod settings UI with a small set of accessible presets: Original, Blue, Green, Purple, Orange and Teal.
3. Generate dedicated theme attributes/styles at patch time for the seven verified semantic tokens and each preset.
4. Add a runtime Java helper that resolves the saved selection once per process and applies the matching generated style after TikTok creates/applies a theme.
5. Keep all original TikTok theme values as the default and fallback. If the runtime setting or generated style is absent, do nothing.
6. Keep warning/danger colors and the `ea` exception out of the accent mapping.

### Phase 2 — theme lifecycle hooks

HushFeed applies its picker after TikTok's theme construction through narrow hooks around:
- `Resources.Theme.applyStyle(int, boolean)`
- `Context.setTheme(int)`
- `AppCompatActivity.setTheme(int)`
- TikTok-created `ContextThemeWrapper` instances
- Dialog construction

Port these hooks to the ReVanced patcher APIs used by this repository. Do not copy Morphe-specific patch APIs verbatim. Each insertion point must have a 48.1.3 fingerprint, exact expected match count, and a fatal patch-specific error if it changes or becomes ambiguous.

### Phase 3 — separate artwork

Only after the semantic palette works:
- Add `btg` follow-plus recoloring as a separate asset hook.
- Add `bv1` and `bw7` badge handling as separate shape hooks.
- Investigate Like/Save assets and animations independently; do not assume the feed action resource IDs are sufficient.

### Phase 4 — verification

Automated checks must verify:
- all seven token pairs exist in both dark and light palettes;
- only the intended semantic tokens point at the recolored attributes;
- danger/warning and `ea` remain unchanged;
- every generated preset style contains all seven token values;
- missing/duplicate tokens or hook sites fail the build with the exact failing feature name;
- the original/no-picker path is byte-for-byte unchanged at the resource layer;
- DEX and APK signing checks still pass.

Device verification should cover light, dark and AMOLED modes; feed buttons and red text; profile/follow plus; inbox count and dot; dialogs; screen changes; and saved selection after app restart.

## 5. Important behavior distinction

HushFeed's current picker reads the selected value once per process. A new selection is applied on the next app start, not instantly to the already-rendered screen. The first UltraMod port should preserve that stable behavior. True live switching without restart is a separate follow-up requiring safe invalidation/reapplication of existing themed views; do not claim live switching until that is implemented and tested.

## 6. Scope and safety rails

- Work only on `ultramod/48.1.3-port`.
- Do not modify the stable 1.2 branch or `ultramod/ui-experiments`.
- Do not add HushFeed as a bundled module.
- Preserve existing UltraMod patches and settings keys.
- Keep the original palette as default.
- HushFeed is GPL-3.0 and this repository is GPL-3.0; any actual code port must retain applicable notices and identify modifications.
- No production patch or APK was changed by this research commit.
