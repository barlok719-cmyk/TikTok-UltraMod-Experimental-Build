# Feed action visibility and live themes — research notes

Date: 2026-12-03  
Target UltraMod base: TikTok 48.1.2, package `com.zhiliaoapp.musically`  
Research branch: `ultramod/ui-experiments`

## Executive result

No public ready-made patch was found that declares compatibility with TikTok 48.1.2. The closest maintained implementation is HushFeed v0.86.0, which targets TikTok 48.0.4. Its overlay implementation is the best architectural reference, but it must be validated against 48.1.2 before any port is built.

For live theme changes, TikTokMi is the strongest inspectable source: it recalculates colors at draw time and explicitly repaints tracked visible views after a setting changes. HushFeed's current accent/AMOLED picker is useful for resource-theme hooks, but its own implementation documents that the selected palette takes effect at the next app start, so it does not fully match live switching.

No source files or build workflows were changed as part of this research.

## 1. Feed action visibility

### Current UltraMod state

The current controller in `FeedActionVisibility.java` uses these 14 TikTok resource names:

- Like: `gf_`, `gfb`, `gfa`
- Comment: `ex0`, `er0`, `eqz`
- Favorite: `ie6`, `id5`, `id4`
- Share: `wjj`, `wfq`, `wfp`
- Avatar: `ifn`
- Music: `pss`

The latest device diagnostic reported 14/14 resource names resolved, 3 matching views and 0 hidden views. Resolving a resource name does not prove that the name still identifies the intended live control in the current TikTok version.

### Closest implementation: HushFeed

Sources:
- https://github.com/SysAdminDoc/HushFeed
- https://github.com/SysAdminDoc/HushFeed/blob/main/extensions/tiktok/src/main/java/app/morphe/extension/tiktok/feed/VideoOverlayHider.java
- https://github.com/SysAdminDoc/HushFeed/blob/main/patches/src/main/kotlin/app/morphe/patches/tiktok/interaction/videooverlays/HideVideoOverlaysPatch.kt
- https://github.com/SysAdminDoc/HushFeed/blob/main/extensions/shared/library/src/main/java/app/morphe/extension/shared/GlobalLayoutHook.java
- https://github.com/SysAdminDoc/HushFeed/releases/tag/v0.86.0

HushFeed v0.86.0 declares TikTok 48.0.4 as its target. Its current rail table uses the same 14 child resource names listed above, tagged in source as 48.0.4. It additionally understands the action-column container `lkv`, feed-cell root `view_rootview`, and count-row wrappers.

Important architectural differences from the current UltraMod controller:

1. It injects installation into both `MainActivity` and `DetailActivity`.
2. It tracks which activity/window is actually in front rather than assuming the first MainActivity remains the active feed window.
3. It owns and moves one global-layout listener as the active root changes.
4. It collects candidate views per feed cell and selects the active candidate, instead of hiding every matching ID indiscriminately.
5. It treats button icons, count rows and count text as separate but paired targets, and handles wrappers/layout changes.

The current UltraMod patch injects only `MainActivity.onCreate` and uses a simpler root listener. The HushFeed implementation is therefore a concrete architecture to port, not a drop-in patch for 48.1.2.

### Compatibility decision

- HushFeed v0.86.0: confirmed target 48.0.4, not 48.1.2.
- UltraMod: target 48.1.2.
- The matching resource names are encouraging, but the 3-view runtime result shows that the 48.1.2 live hierarchy still needs to be identified.
- Do not copy the 48.0.4 ID table into 48.1.2 as if compatibility were proven.
- HushFeed is GPL-3.0; UltraMod's repository is also GPL-3.0. Any code port must retain applicable copyright/license notices and mark modifications.

## 2. In-app themes and live palette changes

### TT You and TT Next feature references

- TikTok You v5.0 is documented as based on TikTok 47.4.3 and includes a UI Element Editor. Public release page: https://tiktokyou.app/
- TikTok Next v47.7.3 is documented as including a beta UI editor, new feed button styles, and accent/background customization. Public page: https://fylio.com/en/hub/android/tiktok/next

These projects demonstrate the desired product behavior, but their implementation source is not publicly available in the references checked. Their base TikTok versions are older than UltraMod's 48.1.2.

### Best inspectable live-theme architecture: TikTokMi

Source:
- https://github.com/fuckramochka/tiktokmi
- https://github.com/fuckramochka/tiktokmi/blob/67ccb08b3434790443d084eb767db97fd8cfb3fb/inject/java/mi/tiktokmi/Themes.java
- https://github.com/fuckramochka/tiktokmi/blob/67ccb08b3434790443d084eb767db97fd8cfb3fb/inject/java/mi/tiktokmi/Accent.java
- https://github.com/fuckramochka/tiktokmi/blob/67ccb08b3434790443d084eb767db97fd8cfb3fb/inject/java/mi/tiktokmi/AppearanceColors.java

Useful techniques found:

1. Route TikTok's color drawing calls through a cached palette transform, rather than changing only a small set of resource colors.
2. Recolor eligible theme colors, drawables, backgrounds and selected semantic UI roles while leaving media artwork and unrelated brand colors alone.
3. Keep a per-view record of the colors the mod changed, so recycled views can be restored or recolored without corrupting TikTok's own colors.
4. Invalidate cached translations when the user changes the palette.
5. Repaint tracked visible roots after a palette change, so the current screen updates without restarting the app.
6. Support separate roles such as accent, background, surface, text, divider, selected tab, navigation icon, controls, progress and like color.

This is the better reference for the requested live theme picker. It is broader than a simple accent replacement and can be introduced in stages.

### HushFeed theme code: useful but not fully live

HushFeed's `AccentPick` and `AmoledTheme` patch TikTok theme creation hooks and provide in-app pickers, but their source explicitly says the selected color is read once per process and takes effect at the next start. Use it as a reference for Android theme/resource hooks, not as the sole live-preview implementation.

## 3. Recommended implementation order

1. Keep the known-good branch `ultramod/experimental-full-build` untouched.
2. Keep all experiments on `ultramod/ui-experiments`.
3. For overlays, first map the actual 48.1.2 feed-cell/action-column hierarchy. Then port the HushFeed lifecycle and active-cell selection model, with per-control diagnostics. Do not schedule a build until the mapping and patch points are verified.
4. For themes, prototype a small live palette using TikTokMi's cache invalidation and visible-root repaint model. Start with accent, background, surface, text and navigation controls; preserve original colors as the fallback.
5. Combine changes into one controlled build only after static checks and version-specific anchors pass.

## 4. Current status

- Overlay patch: research candidate identified; 48.1.2 compatibility not yet proven.
- Live theme patch: implementation model identified; no UltraMod code changed yet.
- APK builds: none launched by this research.
