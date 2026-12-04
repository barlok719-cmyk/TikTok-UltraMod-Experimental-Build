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

## 5. Code-level audit (2026-12-03)

### UltraMod feed controller

Reviewed:
- `revanced-patches/extensions/tiktok/src/main/java/app/revanced/extension/tiktok/feed/FeedActionVisibility.java`
- `revanced-patches/patches/src/main/kotlin/app/revanced/patches/tiktok/interaction/overlays/FeedActionVisibilityPatch.kt`

Confirmed from source:
- The patch resolves and injects only `MainActivity.onCreate`.
- The extension stores one `activeActivity` reference and attaches a listener to that activity's `android.R.id.content` root.
- The recursive walk scans the entire selected root, but it does not identify the foreground feed window, does not attach to a detail pager, and does not scope rail targets to a feed cell.
- Diagnostics report total IDs resolved, total views matched and total hidden. They do not identify which of the 14 names matched, nor the Activity class/root being scanned.
- The observed device result (14/14 resolved, 3 matched, 0 hidden) is therefore insufficient to distinguish a wrong window from changed/misidentified 48.1.2 controls.

### HushFeed lifecycle and target selection

Additional source inspection confirms:
- Its detail pager class is `com.ss.android.ugc.aweme.detail.ui.DetailActivity`; main feed class is `com.ss.android.ugc.aweme.main.MainActivity`.
- It injects the same install entry point into both `onCreate` methods.
- Its `FrontWindow` tracks resumed feed activities and moves the listener to the activity actually in front. This also handles duplicate/recreated MainActivity instances.
- Its `GlobalLayoutHook` owns one listener and detaches/rebinds it when the content root or its ViewTreeObserver changes.
- It scopes feed furniture under `view_rootview` when that root is available, then selects current candidates. It pairs each action icon with its count row and count text; hiding an icon alone can leave the count visible and make the switch appear ineffective.
- Its resource table and hierarchy notes are explicitly tied to TikTok 48.0.4 (and earlier observations); they are not proof of 48.1.2 compatibility.

### Live theme implementation scope

Additional TikTokMi inspection confirms:
- `Accent.set()` clears cached translations and triggers visible-root repainting.
- `Themes.repaintVisible()` increments the palette epoch, revisits weakly tracked roots, repaints theme-owned drawing calls and semantically named views, and invalidates the roots.
- `AppearanceColors` stores per-role overrides and remembers original text colors, backgrounds and image filters per view so recycled views can be restored safely.
- Its walk is bounded and avoids media artwork; it does not recolor every arbitrary pixel or every view indiscriminately.
- UltraMod's current TikTok extension tree has no equivalent TikTok live-theme controller. Existing generic color-picker UI is not itself a live theme engine.

## 6. Implementation gate before any APK build

Do not port the 48.0.4 resource table as-is. First prepare a 48.1.2 diagnostic/controller change on this branch only:
1. Add foreground-window tracking for the patched MainActivity and, if the 48.1.2 fingerprint resolves, DetailActivity.
2. Report the active Activity class, content-root identity, and per-resource-name view counts (not only the aggregate).
3. Record whether each matched control is inside a `view_rootview` feed cell and whether its paired count row/text exists.
4. Keep visibility changes disabled in the diagnostic until the 48.1.2 mappings are verified; this prevents hiding unrelated views if an obfuscated name was reassigned.
5. Separately design a small live-theme prototype around palette invalidation and visible-root repaint. Do not copy TikTokMi wholesale; its cache, settings, role classifier, drawable handling and patch hooks are interdependent.

No APK build was launched and no application source or workflow was modified during this code-level audit.

## 7. Diagnostic probe implemented (2026-12-03)

Branch: `ultramod/ui-experiments`

Source change:
- `FeedActionVisibility` now registers `Application.ActivityLifecycleCallbacks` from the existing MainActivity hook.
- It tracks the foreground `MainActivity` and `DetailActivity` by lifecycle state and attaches the layout listener only to the active content root.
- The probe reports every target resource separately, total matches, `view_rootview` cell count, whether each target is nested inside a cell, and the first matched target's parent path.
- It detaches the listener when the tracked Activity pauses or is destroyed.
- The existing settings diagnostic line now displays this richer report.

Safety gate:
- This revision is diagnostic-only. It contains no `setVisibility` calls and does not hide or alter any TikTok views.
- The existing MainActivity injection point remains after `INVOKE_SUPER`; no DetailActivity bytecode fingerprint was added because lifecycle callbacks capture the foreground detail window without introducing another fragile fingerprint.
- No APK build or workflow run was launched. Runtime compatibility is not yet established.
- Next validation is one controlled build only after static review of the Java/patch sources; install and inspect the per-ID report in both the main feed and a video opened into DetailActivity before implementing visibility changes.


## 8. Architecture comparison: HushFeed overlay controller (2026-12-04)

Inspected the actual extension and shared listener source at:
- https://github.com/SysAdminDoc/HushFeed/blob/408def46f9926a62d606af7b3d04126ef388cb93/extensions/tiktok/src/main/java/app/morphe/extension/tiktok/feed/VideoOverlayHider.java
- https://github.com/SysAdminDoc/HushFeed/blob/408def46f9926a62d606af7b3d04126ef388cb93/extensions/shared/library/src/main/java/app/morphe/extension/shared/GlobalLayoutHook.java

Confirmed implementation details:
- HushFeed performs a grouped hierarchy traversal, collecting candidate views for multiple logical targets in one walk.
- It selects the first currently present candidate for each logical target, then applies each setting to the selected target rather than indiscriminately hiding every view with a matching short ID.
- The target model separates the action rail, avatar, like/comment/favourite/share controls, count rows, count text, music title and music-cover/disc. It also accounts for elements outside the feed cell and for the detail pager.
- The source explicitly identifies `view_rootview` as the feed-cell root and scopes selected targets to a cell where required. It notes that `long_press_layout` is a sibling, not an ancestor of the action rail.
- HushFeed preserves/restores visibility state and re-applies its state as TikTok rebinds or relays out views. It uses weak references for tracked views/roots.
- `GlobalLayoutHook` detaches from replaced roots and observers, including the case where a reused root gets a new ViewTreeObserver. This is safer than the current UltraMod listener lifecycle.
- HushFeed's controller is much larger than the feature we need; porting the whole file would pull in unrelated Clear Display, fade, navigation, status-bar, search-module and other dependencies. The right approach is to extract the minimal lifecycle, traversal, target-selection and restore-state concepts.

Version caution:
- The inspected HushFeed source has numerous candidate IDs explicitly tagged `48.0.4`, while its top-level historical comment still describes an earlier declared build (47.1.4). The repository research notes/releases identify v0.86.0 with TikTok 48.0.4, but this mixed historical commentary is another reason to verify the exact release manifest and APK fingerprint rather than treating every constant as authoritative.
- No HushFeed target ID is yet proven against the UltraMod 48.1.2 APK.

### UltraMod comparison

The current experimental `FeedActionVisibility.java`:
- tracks the foreground MainActivity/DetailActivity through application lifecycle callbacks;
- scans the content tree recursively and reports per-ID counts;
- detects whether a target is inside `view_rootview`;
- remains diagnostic-only and makes no visibility changes.

It still lacks HushFeed's logical target grouping, per-feed-cell candidate selection, paired icon/count target model, and robust observer rebinding. The current 14 short names are not enough to safely implement the switch.

Implementation decision:
1. Keep the diagnostic probe until the 48.1.2 live hierarchy is understood.
2. Design a small UltraMod controller that models each logical control as a group of version-verified candidate IDs, including icon + count row + count text.
3. Scope feed controls to the active `view_rootview` cell and treat detail-pager-only elements separately.
4. Track only views changed by UltraMod and restore only those views, without overriding a visibility decision TikTok made later.
5. Rebind one listener safely when the foreground root/observer changes.
6. Do not copy HushFeed's complete class or its 48.0.4 IDs as a ready-made implementation.

## 9. Component lifecycle interception reference: TiktokPatchXposed (2026-12-04)

Inspected:
- https://github.com/hik0w/TiktokPatchXposed/blob/d9619d7bbdc4bcd31bd7c3d02290f1bf5e2ec8c8/source/app/src/main/java/com/golda/patchertiktok/Overlay.java

Confirmed mechanism:
- It resolves a list of TikTok component classes through its runtime class loader.
- For each resolved class, it looks up `onViewCreated(View)` (often inherited from the component base class), then hooks the method after execution.
- It identifies the component kind from the hooked receiver class, obtains the created View argument, stores the View in a weak map, and attaches a pre-draw enforcement callback.
- It restores visibility only for views the module itself changed. The component route can fall back to position-based overlay detection when expected component classes are absent.

Relevance to ReVanced:
- This confirms a second viable architecture: component creation interception can give direct ownership of a view instead of repeatedly discovering it by resource ID.
- Xposed itself is not reusable in the ReVanced patch pipeline. A possible adaptation would be a narrowly fingerprinted bytecode injection into the corresponding TikTok component method, calling an UltraMod extension callback.
- This is only a research candidate. No evidence yet establishes that the component classes or exact `onViewCreated(View)` methods used by TiktokPatchXposed exist with compatible descriptors in TikTok 48.1.2.
- Before any implementation, inspect the 48.1.2 DEX for the component class names, inheritance, method owner and descriptor; compare the resulting View role with the live diagnostic hierarchy. Do not add broad reflection hooks or guess class names.

## 10. Live theme architecture comparison (2026-12-04)

Inspected TikTokMi:
- https://github.com/fuckramochka/tiktokmi/blob/67ccb08b3434790443d084eb767db97fd8cfb3fb/inject/java/mi/tiktokmi/Themes.java
- https://github.com/fuckramochka/tiktokmi/blob/67ccb08b3434790443d084eb767db97fd8cfb3fb/inject/java/mi/tiktokmi/AppearanceColors.java
- https://github.com/fuckramochka/tiktokmi/blob/67ccb08b3434790443d084eb767db97fd8cfb3fb/inject/java/mi/tiktokmi/Accent.java

Confirmed design:
- TikTokMi separates global theme transformation from explicit semantic role overrides (accent, background, surface, text, secondary text, divider, selected tab, navigation icon, controls, switch, progress, profile and nickname).
- The global theme engine only transforms colours identified as TikTok theme-owned; it deliberately avoids media artwork, brand colours and arbitrary white elements over video.
- The live refresh mechanism stores weak references to visible screen roots. On a palette change it invalidates its palette epoch/cache and repaints each surviving root, then refreshes role-based colours, badges and accents and invalidates the root.
- The view walk is bounded by depth and node budget. It avoids an unrestricted full-tree walk on every layout pass because that would be expensive during scrolling.
- Per-view original text colours, backgrounds, image filters and tints are remembered so recycled views can be restored or recoloured without permanently replacing TikTok's own values.
- TikTokMi's own source comments explain why build-time bytecode rewriting alone is insufficient: backgrounds inflated from XML are often created by framework code, so already-inflated views need a separate repaint pass.

Inspected TokkiYou's theme source:
- https://github.com/ReCraftsLabs/TokkiYou/blob/d1ac60f8e9e8d88b1a19de425c7e5f4edbf4fa36/inject/java/cat/narezany/tokkiyou/Themes.java
- https://github.com/ReCraftsLabs/TokkiYou/blob/d1ac60f8e9e8d88b1a19de425c7e5f4edbf4fa36/inject/java/cat/narezany/tokkiyou/Accent.java
- https://github.com/ReCraftsLabs/TokkiYou/blob/d1ac60f8e9e8d88b1a19de425c7e5f4edbf4fa36/tokkiyou/dexpatch.py

TokkiYou's inspected code confirms hooks around Android colour acquisition APIs such as Resources.getColor and TypedArray.getColor, plus semantic theme-attribute handling. It is useful corroboration for intercepting colour reads, but it is not evidence that those same call sites cover every TikTok 48.1.2 colour path.

### UltraMod gap and proposed scope

The current experimental branch's research/code review identifies a generic colour-picker UI but no equivalent live theme engine. Existing partial recolouring of selected controls is not a complete palette system.

Recommended implementation design (not yet implemented):
1. Audit the existing UltraMod colour settings and all current colour-related hooks; preserve their current behavior and settings compatibility.
2. Extract the exact 48.1.2 colour-read/draw call sites from the target APK and verify their owners/descriptors before writing fingerprints.
3. Build a small semantic palette model with original-colour fallback. Start with accent, primary background, surface, primary text, secondary text, divider and navigation/control icons.
4. Add a bounded visible-root repaint mechanism for views that Android inflated from XML and which therefore bypass patched TikTok bytecode.
5. Track original values per view and avoid media/image artwork, video overlays, creator content, brand colours and arbitrary whites.
6. Add explicit cache invalidation and a single UI-thread refresh after a setting change; avoid full-tree repainting on every scroll/layout.
7. Treat icons/drawables and animations as separate follow-up coverage. Some static resources or pre-rendered assets may still require build-time resource changes.

### Status after this research pass

- HushFeed architecture: source inspected; design concepts identified; 48.1.2 IDs not proven.
- TiktokPatchXposed: component lifecycle strategy inspected; 48.1.2 class/method compatibility not proven.
- TikTokMi: live palette/cache/repaint architecture inspected.
- TokkiYou: colour API interception and semantic theme handling inspected.
- UltraMod source: no implementation changes made in this pass.
- No APK build or workflow run launched.
- Next gate: inspect the exact 48.1.2 APK/Dex artifact and its available diagnostic output; map overlay component anchors and colour call sites. Only after that should a minimal implementation be proposed.


## 11. Run #25 artifact review against the actual TikTok 48.1.2 APK (2026-12-04)

Reviewed the retained artifacts from workflow run `47134295222` / commit `b85493494db1d9a1debe0bb355cb4efbb4602df0`.

Source APK identity from `build-context.txt`:
- Package: `com.zhiliaoapp.musically`
- Version: `48.1.2`
- Version code: `2024801020`
- SHA-256: `67aae21055e34b925c5a30533d7644a4bdf99525eee989e6348e748e39d1bbf7`
- DEX files: 60

### What the retained DEX report does and does not prove

The `tiktok-dex-fingerprint-analysis` artifact contains a selective candidate-smali report for older seekbar/profile-background markers. It retained 15 candidate classes across the DEX set, but it is not a full class/method inventory and did not scan for the HushFeed action-rail candidates or the TiktokPatchXposed component hooks.

Therefore:
- It does not establish whether the Xposed project's component classes exist in 48.1.2.
- It does not establish whether compatible `onViewCreated(View)` methods exist.
- It does not identify the 48.1.2 theme/color method call sites.
- The previous statement that the probe's IDs resolved 14/14 is only a resource lookup result, not proof that those IDs are the correct action controls.

### Resource-table colour audit

The retained `color-audit-full-original.txt.gz` is a full resource-table dump from the official, pre-patched 48.1.2 APK. The contextual audit reports 2,116 colour-resource entries across five packages; 1,883 belong to the main `com.zhiliaoapp.musically` package.

In the main package, the audit exposes only five colour resources with night-qualified values (`dx`, `hy`, `hz`, `i0`, `i1`) and one night-qualified style (`s6`). Examples of the default/night pairs include:
- `dx`: `#FFB20AFF` / `#FFD63CFF`
- `hy`: white / black
- `hz`: black / white
- `i0` and `i1`: dark-theme greys / translucent white

Interpretation:
- The resource table alone is not a ready-made full palette map. Most of TikTok's 48.1.2 appearance cannot be explained by a large set of simple `values-night` colour overrides.
- This supports investigating the runtime theme/design-system path and color-acquisition methods, as in TikTokMi/TokkiYou, rather than attempting a broad resource replacement.
- It does not prove that every runtime colour is reachable through a single Android API hook. The DEX call sites still need to be enumerated and classified.

### Run #25 build status

The patch log confirms that `Feed action visibility` patched successfully and the APK pipeline completed. The diagnostic controller is still diagnostic-only; no view visibility mutation was introduced by this run. The run's retained artifacts are analysis outputs, not evidence of successful live hide/show behavior on a device.

### Updated next gate

Before implementation, add a separate targeted DEX inventory pass (analysis-only) that:
1. Searches all 60 DEX files for component classes and inherited `onViewCreated(View)` methods identified from TiktokPatchXposed.
2. Searches for HushFeed's relevant component/anchor fingerprints and class/method descriptors, not just its resource IDs.
3. Enumerates colour acquisition and drawing call sites (Resources/Context/TypedArray, theme attribute resolution, Paint/Drawable/icon tint paths) and groups them by owner/descriptor.
4. Retains only the matching class smali plus a compact report, rather than exporting all DEX contents.
5. Does not alter app source, patch behavior, stable/private branches or build outputs.

After that targeted report, compare exact method descriptors and class inheritance against the public reference implementations. Only then decide whether the overlay controller or a minimal live-theme prototype is ready for a code change.


## 12. Read-only targeted DEX inventory workflow

Added a dedicated analysis-only workflow and scanner on `ultramod/ui-experiments`:

- `.github/workflows/tiktok-48-dex-inventory.yml`
- `tools/tiktok_accent/dex_inventory.py`

The workflow is `workflow_dispatch` only. It downloads the existing `tiktok-ultramod-apk` and `tiktok-patch-report` artifacts from run `47134295222`; it does not invoke the patch/build workflow. Before scanning, it checks the APK ZIP, confirms the package and version against `build-context.txt`, records the artifact SHA-256, and counts DEX entries.

The scanner:
- checks all DEX files for the TiktokPatchXposed component class descriptors and HushFeed anchor markers;
- disassembles only DEX files containing relevant component/API marker strings;
- checks whether target component classes directly declare `onViewCreated` candidates;
- inventories Android color acquisition and view/drawable tint call sites;
- retains complete candidate Smali classes and emits `overlay-theme-dex-inventory.txt`.

Safety boundary: read-only analysis only. It does not modify the APK, DEX, patch sources, stable/private repository, or any build branch. A class/API string match is evidence for further inspection, not proof of runtime behavior or complete theme coverage.

To start it, open the workflow on the experimental repository and choose **Run workflow** on branch `ultramod/ui-experiments`, leaving source run ID `47134295222`:
https://github.com/barlok719-cmyk/TikTok-UltraMod-Experimental-Build/actions/workflows/tiktok-48-dex-inventory.yml


## 13. Targeted DEX inventory results — TikTok 48.1.2 (2026-12-04)

The corrected read-only workflow completed successfully:
- Run: [47237174927](https://github.com/barlok719-cmyk/TikTok-UltraMod-Experimental-Build/actions/runs/47237174927)
- Source branch: `ultramod/ui-experiments`
- Artifact: `tiktok-48.1.2-overlay-theme-dex-inventory` (artifact ID `15789697415`)
- APK inside the artifact: `Tik-Tok UltraMod 1.1.apk`
- APK SHA-256: `214ba07bfb5637ba8ca17ef09f6995b764c3b5359caceaa953dae05772f2b2f1`
- 60 DEX files were scanned; no APK or DEX entry was modified.

### Overlay component findings

The report finds all 13 requested component-name fingerprints somewhere in the 48.1.2 DEX set, including:
- `VideoDiggAssem`
- `VideoCommentAssem`
- `VideoFavoriteAssem`
- `VideoShareAssem`
- `VideoMusicCoverAssem`
- `VideoMusicTitleAssem`
- `FeedAvatarAssemWrap`
- `VideoDescAssem`
- `VideoAuthorInfoRelationAssem`
- `VideoInfoGenreTagContainerAssem`
- `TakoAssem` and `TakoAssemRoof`
- feed interaction-area/root-related fingerprints.

More importantly, the candidate inventory contains concrete classes that directly declare `onViewCreated(Landroid/view/View;)V`, including the named feed classes `VideoDiggAssem`, `VideoCommentAssem`, `VideoFavoriteAssem`, `VideoShareAssem`, `VideoMusicCoverAssem`, `VideoMusicTitleAssem`, `FeedAvatarAssemWrap`, `VideoDescAssem`, `VideoAuthorInfoRelationAssem`, and `TakoAssem`, plus related feed containers. This is the first static evidence that the lifecycle-hook approach has usable 48.1.2 anchors; it is materially stronger than the earlier resource-ID-only diagnostic.

Caution: the report also contains obfuscated aliases, synthetic/lambda classes and multiple implementations associated with the same readable component string. A readable-name string match alone is not a safe bytecode fingerprint. Before writing a patch, inspect the retained Smali for the exact class descriptor, superclass, method body, invocation shape and view argument semantics. Then select one stable implementation per logical control and verify it against the feed hierarchy.

### Theme/color findings

The broad inventory reports:
- 6,519 classes with color-related calls retained;
- 6,579 methods with matching Android color calls.

This is intentionally a broad callsite census, not a ready-made theme patch map. Generic methods such as `setTextColor`, `getColor` and `setBackgroundColor` occur throughout the app, so the raw total is not evidence that all of those sites should be hooked. The report includes feed-related owners and methods that can now be filtered into a smaller semantic set. No color hook or recoloring code was added.

### Scanner limitation discovered

The first report header says all 60 DEX files contain target strings/API markers. This is largely caused by common Android color API names being present in many DEX files; it does not mean every DEX contains a relevant feed component. The component-coverage section and retained candidate Smali are more useful than the per-DEX marker count. A follow-up should narrow the theme analysis to specific TikTok design-system owners, feed component owners, theme attribute/resource resolution, and actual drawable/tint call chains.

### Decision / next step

- Overlay: **static lifecycle anchors found in 48.1.2**. Proceed to a focused manual Smali review of the exact candidates; do not implement visibility changes yet.
- Theme: **inventory obtained, but not yet classified enough for a safe hook**. Narrow and group the relevant color callsites before proposing code.
- No application source, stable/private branch, patch behavior or APK build was changed by this workflow.


## 14. Manual Smali review of lifecycle anchors (2026-12-04)

Reviewed the retained candidate Smali from run `47237174927` directly, rather than relying on the scanner's readable-string matches.

### Confirmed direct lifecycle implementations

The following full, non-obfuscated class descriptors are present in the 48.1.2 APK and each directly declares `onViewCreated(Landroid/view/View;)V`:

| Component | DEX | Superclass |
|---|---|---|
| `feed.assem.digg.VideoDiggAssem` | classes2.dex | `BaseCellSlotComponent` |
| `feed.assem.videocomment.VideoCommentAssem` | classes8.dex | `BaseCellSlotComponent` |
| `feed.favorite.VideoFavoriteAssem` | classes31.dex | `BaseCellSlotComponent` |
| `feed.assem.share.VideoShareAssem` | classes39.dex | `BaseCellSlotComponent` |
| `feed.assem.music.VideoMusicCoverAssem` | classes2.dex | `BaseMusicCoverAssem` |
| `feed.assem.music.VideoMusicTitleAssem` | classes14.dex | `BaseCellSlotComponent` |
| `feed.assem.desc.VideoDescAssem` | classes31.dex | `BaseCellSlotComponent` |
| `feed.assem.videoauthorinfo.VideoAuthorInfoRelationAssem` | classes5.dex | `BaseCellSlotComponent` |
| `feed.assem.avatar.FeedAvatarAssemWrap` | classes17.dex | `BaseCellSlotComponent` |
| `feed.assem.tikbot.TakoAssem` | classes6.dex | `BaseCellSlotComponent` |
| `feed.assem.tikbot.TakoAssemRoof` | classes5.dex | `BaseCellSlotComponent` |

The first nine are the core action/metadata elements relevant to feed overlays; Tako components are additional feed UI. This is a much stronger anchor set than obfuscated aliases: the full class descriptors, superclass declarations and method signatures are present in retained Smali.

### Method-body verification

For the core classes, reviewed method bodies show that:
- The `View` argument is passed to the superclass `onViewCreated(View)` implementation.
- The component then performs its own initialization against that same view argument or obtains its content view through the component API.
- The methods are concrete instance methods, not merely string references or synthetic lambda holders.
- The component classes share the `BaseCellSlotComponent` lifecycle contract, except `VideoMusicCoverAssem`, which derives from `BaseMusicCoverAssem` and still directly overrides the same lifecycle signature.

This confirms a plausible post-invocation interception point for these exact component types. It does not yet prove that every component root is the specific icon/count view to hide: the argument is the component's content root, so the next stage must map descendants and pair icon/count controls.

### Important distinction: interaction-area container

The full class `com.ss.android.ugc.feed.platform.componentmanager.view.InteractAreaRootLayout` is also present, but it is an Android view container subclass, not an Assem component. It does not declare `onViewCreated(View)`. Treat it as a hierarchy anchor/container, not as a lifecycle hook target.

### What this unlocks

A narrow ReVanced patch can now be designed around the 11 exact component descriptors above, rather than broad reflection or guessed names. The likely callback contract is: after each verified component's own `onViewCreated(View)` completes, pass the component identity and content-root view to an UltraMod extension controller. The controller can then resolve intended child targets, track them weakly, and restore only changes made by UltraMod.

Before implementing that callback, still inspect:
1. Exact method instruction boundaries and register/parameter layouts for each target.
2. Whether the current ReVanced patch framework can fingerprint these class/method descriptors robustly across this APK.
3. The component's actual content layout ID and its `onViewCreated` child lookups for icon, count wrapper and count text.
4. Whether a component is reused across feed cells and whether its root is rebound; avoid retaining stale views.
5. Whether the right-rail controls are nested under a single `view_rootview` or split between cell and overlay roots.

### Decision

- Lifecycle anchor feasibility: confirmed statically for 11 exact component classes in 48.1.2.
- Safe hide/show mapping: not yet confirmed.
- No source code or patch behavior was changed. No APK build was launched.
- Next action: extract each component's `contentLayoutId()` and its `onViewCreated` child lookups, then correlate those resource IDs with the existing 48.1.2 resource-name table and HushFeed's logical icon/count groups. Only after this mapping should the diagnostic hook be added.


## 15. Component layout and child-ID correlation (2026-12-04)

Extracted the exact `contentLayoutId()` values from the 48.1.2 component Smali and resolved those resource IDs against the original APK resource-table audit artifact from run `47134295222`.

### Core component layouts

| Component | Layout resource ID | Resource entry | Child IDs directly looked up in `onViewCreated` |
|---|---:|---|---|
| VideoDiggAssem | `0x7f0d0977` | `layout/b_y` | `gg0`, `gfv`, `gg1`; also `ggb` is passed to the hardware-layer helper |
| VideoCommentAssem | `0x7f0d0974` | `layout/b_v` | `erl`, `eri`, `et1`, `est`, `esp`, `es9`, `exo`, `ero` |
| VideoFavoriteAssem | `0x7f0d097a` | `layout/ba1` | `iff`, `iea`, `ie5`, `iec` |
| VideoShareAssem | `0x7f0d097e` | `layout/ba5` | `wey`, `wee`, `web`, `gnz` |
| VideoMusicCoverAssem | `0x7f0d0975` | `layout/b_w` | `ppx`, `ppq`, `pq0`, `qqw`, `q9x`, `ppy`, `eaf`, `ppz`, `psc`, `psn`, `psl`, `zh5`, `ppv`, `ptz`, `pty`, `pu0`, `pu1`, `fgl`, `psm` |
| VideoMusicTitleAssem | `0x7f0d0983` | `layout/ba_` | `pti`, `ptm`, `pry`, `oaw`, `q40`, `pos`, `psj`, `poj`, `pok`, `poi` |
| VideoDescAssem | `0x7f0d0976` | `layout/b_x` | No direct `findViewById` call in its `onViewCreated` body; it uses the component content root and delegated setup |
| VideoAuthorInfoRelationAssem | `0x7f0d0982` | `layout/ba9` | `tv_post_time`, `v4y`, `xyc`, `title`, `xvu`, `ynp`, `yno`, `xaa`, `xa_`, `xab`, `elr`, `elo`, `elt`, `els`, `axr`, `axt`, `axs` |
| FeedAvatarAssemWrap | `0x7f0d0946` | `layout/b9m` | `bxa`, `igw`, `user_avatar`, `user_avatar_border`, `x51`, `x4y`, `th4`, `user_avatar_live`, `bxe`, `j40`, `j3_`, `j4h`, `iwq`, `user_avatar_layout_indicator` |

The inventory also contains `TakoAssem` (`layout/b_o`) and `TakoAssemRoof` (`layout/b_q`), which are separate feed assistant UI elements rather than the core right-rail controls. `FeedAvatarAssemWrap` also returns a second layout ID (`0x7f0d0952`, `layout/b9y`) in a conditional path; this needs to be preserved when mapping avatar variants.

### Important mismatch with the current UltraMod diagnostic IDs

The current `FeedActionVisibility.java` scans these 14 names:
- Like: `gf_`, `gfb`, `gfa`
- Comment: `ex0`, `er0`, `eqz`
- Favorite: `ie6`, `id5`, `id4`
- Share: `wjj`, `wfq`, `wfp`
- Avatar: `ifn`
- Music: `pss`

None of those exact names appears in the direct `findViewById` child-ID lists extracted from the corresponding core component methods above. This does **not** prove they are irrelevant: they may belong to a wrapper or a different ancestor/layout branch. But it does prove that the old diagnostic's 14/14 resource resolution cannot be treated as confirmation that it is observing the component-owned controls.

Some names are visually similar but not identical (for example, `exo` versus `ex0`, `ero` versus `er0`); they must not be conflated. The component methods also directly bind several actual child views into fields, providing a better starting point for role classification than guessing from short resource names.

### Consequence for implementation

Do not simply replace the current ID list with every child ID above. Each component layout contains auxiliary views, state-specific variants and multiple sub-elements. The next step is to inspect the layout XML (or equivalent inflation metadata) and the relevant component field usage to classify, for each logical control:
1. icon/image view;
2. count text;
3. count/background wrapper;
4. any outer container that controls spacing/touch area;
5. alternate views for liked/favorited/shared/hidden states.

Then correlate these child groups with the HushFeed logical target model. Keep the existing diagnostic-only behavior until the mapping is complete.

### Updated decision

- Exact component roots/layout IDs: identified for all core components.
- Direct child resource IDs: extracted and resolved to resource names.
- Existing 14-name diagnostic: not yet proven to target those component-owned controls; none is a direct child lookup in the reviewed component methods.
- Next research task: decode only the relevant layout XMLs from the existing 48.1.2 APK and inspect component field use to pair icons/counts. No source behavior or APK has been changed.


## 16. Decoded 48.1.2 component layout XML — action groups identified (2026-12-04)

The successful read-only workflow run **47241870282** decoded the selected layout resources from the exact UltraMod 1.1 / TikTok 48.1.2 APK (SHA-256 `214ba07bfb5637ba8ca17ef09f6995b764c3b5359caceaa953dae05772f2b2f1`). All 12 requested layout resources were decoded; the archive contains the component XML plus the DEX inventory. No APK or app source was modified.

Workflow: https://github.com/barlok719-cmyk/TikTok-UltraMod-Experimental-Build/actions/runs/47241870282  
Artifact: `tiktok-48.1.2-overlay-theme-dex-inventory` (ID `15791843621`).

### Confirmed action component structures

The XML now provides the missing parent/child relationships:

| Logical action | Component layout | Component-owned container | Icon / image | Count label |
|---|---|---|---|---|
| Like | `layout/b_y` | `ggb` (component root) | `gg0` frame containing `gfv` | `gg2` wrapper containing `gg1` |
| Comment | `layout/b_v` | `exo` (inside outer `exn`) | `eri` frame; `est` image; optional `esp` badge | `erm` wrapper containing `erl`; alternate `ero` is initially gone |
| Favorite | `layout/ba1` | `iff` | `iea` frame containing `ie5` | `ied` wrapper containing `iec` |
| Share | `layout/ba5` | `ggb` (inside outer `wi8`) | `web` container containing `wey`; optional overlays `rwx`/`gnz` | `wef` wrapper containing `wee` |

Important: `ggb` is reused as a root ID in both Like and Share layouts. This is safe to distinguish only when targets are scoped to their exact component instance/layout (or component lifecycle callback), not by a global resource-ID scan.

### Other component layouts

- Music cover/disc: `layout/b_w`; root `psl`, with child groups including `ppx`, `ppq`, `pq0`, `qqw`, `q9x`, `ppy`, `psc`, `psn`, `ppv`, `ptz`, `pty`, `pu0`, `pu1`, `fgl`, `psm`, `ppz`, `zh5`, `eaf`. Several are conditional/initially gone; do not hide the whole music component when the intended setting is only music-cover visibility.
- Music title: `layout/ba_`; root `oaw`, with alternate/secondary group `poj` and text/icon children `pti`, `ptm`, `pry`, `q40`, `pos`, `psj`, `pok`, `poi`.
- Description: `layout/b_x`; root `f5g`, with description `desc`, title `title`, and translation/control groups. This is not part of the right action rail.
- Author info: `layout/ba9`; root `ijl`, author row `v4y`, title `title`, and related metadata children.
- Avatar: `layout/b9m` and conditional alternate `layout/b9y`; avatar subtree includes `bxa`, `iwq`, `user_avatar`, `user_avatar_layout_indicator`, `user_avatar_border`, `user_avatar_live` and state overlays. Preserve both variants.
- Tako assistant UI: `layout/b_o` and `layout/b_q`; separate assistant UI, not a like/comment/favorite/share control.

### Correction to the old 14-ID diagnostic

The XML confirms that the old names `gf_`, `gfb`, `gfa`, `ex0`, `er0`, `eqz`, `ie6`, `id5`, `id4`, `wjj`, `wfq`, `wfp`, `ifn`, and `pss` are not the component-owned IDs for these four action layouts. The component-owned IDs are the groups in the table above. Similar-looking names such as `exo` and `ex0`, or `ero` and `er0`, are distinct identifiers.

This explains why the old diagnostic could resolve all 14 resource names yet match only three views and hide none: resource existence was not evidence that the probe was attached to the actual action component descendants.

### Implementation decision — stop broad ID scanning

The static mapping is now sufficient to begin a narrowly scoped prototype based on the verified component lifecycle anchors. Use one callback per exact component type and pass its own content root to the controller. Resolve the component-specific container and its paired icon/count descendants; keep Like and Share separate despite their shared `ggb` short ID. Track/restore only the views changed by UltraMod, and re-apply after component rebinds. Do not globally hide every occurrence of a short resource name.

The next useful step is no longer another broad inventory: implement the minimal component-scoped controller on `ultramod/ui-experiments`, retain diagnostics, and test one control at a time. Keep stable/private branches untouched and do not create an APK build until the static patch review passes. Theme work remains a separate follow-up; this artifact does not yet identify a safe semantic color-hook set.


## 16. TikTok 48.1.2 component-scoped visibility prototype (2026-12-04)

This section supersedes the earlier broad resource-ID diagnosis for the four right-rail actions.

### Verified component/layout mapping

The read-only workflow run `47241870282` successfully decoded the actual XML layouts from the exact APK artifact (SHA-256 `214ba07bfb5637ba8ca17ef09f6995b764c3b5359caceaa953dae05772f2b2f1`).

| TikTok component | Layout | Component-local container to hide | Contents |
|---|---|---|---|
| `VideoDiggAssem` | `b_y` | `ggb` | `gg0` icon frame, `gfv` icon, `gg2/gg1` count row |
| `VideoCommentAssem` | `b_v` | `exo` | `eri/et1` icon frame, `est` icon, `erm/erl` count row |
| `VideoFavoriteAssem` | `ba1` | `iff` | `iea` icon frame, `ie5` icon, `ied/iec` count row |
| `VideoShareAssem` | `ba5` | `ggb` | `web/wey` icon container, `wef/wee` count row |

Important: `ggb` is reused by the Like and Share layouts. It is only safe when found below the matching component's own `onViewCreated(View)` root. A global activity-tree lookup is ambiguous.

The previous diagnostic IDs `gf_`, `gfb`, `gfa`, `ex0`, `er0`, `eqz`, `ie6`, `id5`, `id4`, `wjj`, `wfq`, and `wfp` are not the verified action containers for these four components. Their 14/14 resource resolution did not prove that the live controls had been matched.

### Prototype changes on `ultramod/ui-experiments`

- Replaced the activity-wide ID scan with component-scoped entry points in `FeedActionVisibility`.
- Added hooks after the verified superclass call in the four exact `onViewCreated(View)` methods.
- Each entry point resolves the container only below its own component root.
- Hiding applies to the complete action container, so icon and count disappear together.
- Original visibility is remembered per View in weak maps and restored when the setting is switched off.
- Existing `HIDE_FEED_LIKES`, `HIDE_FEED_COMMENTS`, `HIDE_FEED_FAVORITES`, and `HIDE_FEED_SHARE` settings are reused; the settings screen already calls `FeedActionVisibility.refresh()`.

### Deliberate scope limit

Avatar and music-disc toggles are not part of this first component prototype. Their owning component/layout mappings have not yet been proven to the same standard, so they must not be claimed as implemented by this change.

### Validation gate

The code changes are on the experimental research branch only. The resulting Actions build must compile the extension and patch module successfully, and the patch must find all four exact lifecycle methods. No APK should be treated as ready until that build succeeds; device behavior still needs a single controlled test.

## 17. Favorite intermittent visibility root cause + avatar/music hooks (2026-12-04)

### Favorite: confirmed native visibility overwrite

The intermittent behavior is explained by TikTok's own state renderer, not by a guessed saved-count threshold:

- `VideoFavoriteAssem.onViewCreated(View)` is not the only code controlling the favorite control.
- The component subscribes to favorite state in `onViewAttached(View)` via callback `LX/09u8`.
- That callback calls `VideoFavoriteAssem.pt(LX/06rB;)`.
- `pt(LX/06rB;)` obtains the live component content view, resolves resource ID `0x7f0a2c32`, casts it to `LinearLayout`, and calls `LX/00iU.LJZ(0, view)` to set its visibility. In `layout/ba1`, the only matching `LinearLayout` control container is `iff`.
- The same state-render method also updates the icon frame and count text from state fields.

Therefore the original UltraMod hook ran at `onViewCreated`, then TikTok's later favorite-state callback could set `iff` visible again. This is a deterministic lifecycle ordering conflict. The current static evidence points to favorite-state updates (`LX/06rB`), not a proven dependency on the displayed save count.

### Corrective prototype on `ultramod/ui-experiments`

- Added a second injection at the normal return of `VideoFavoriteAssem.pt(LX/06rB;)`, after TikTok finishes its native visibility update.
- The controller re-resolves `iff`, snapshots its current native visibility, and reapplies the UltraMod preference.
- The baseline is refreshed on each favorite state callback, so turning the setting off can restore the current item's native state rather than an old recycled item's state.
- Added component-scoped hooks for `FeedAvatarAssemWrap` and `VideoMusicCoverAssem`.
- The existing settings already contain `HIDE_FEED_AVATAR` ("Скрывать аватар автора") and `HIDE_FEED_MUSIC` ("Скрывать музыкальный диск"); these toggles previously called `refresh()` but the controller did not handle them.
- Avatar target: the `FeedAvatarAssemWrap` component root, covering both conditional layouts `b9m` and `b9y`.
- Music-disc target: `psl`, the root container in `VideoMusicCoverAssem` layout `b_w`. Music title metadata is a separate component/layout (`ba_`) and is not hidden by this toggle.

### Validation status

The corrective Java controller and Kotlin patch are committed separately on `ultramod/ui-experiments`; GitHub Actions therefore started two automatic builds. The second/latest run is the authoritative build because it contains both commits. Do not copy these changes to the private/stable branch until the latest build succeeds and the three controls (favorite, avatar, music disc) are checked on-device.

## 18. Device validation: build #33 feed action positioning (2026-12-04)

Branch: `ultramod/ui-experiments`  
Build: #33  
Workflow run: `47282785717`  
Commit: `02de350ef163aadddd88cd1339edefff3a6ef720`  
Target: TikTok 48.1.2 / UltraMod 1.1

### User-reported device result

The user installed and tested build #33 and confirmed:

- Feed action icons remain in their original positions.
- Hiding controls no longer causes the remaining icons to shift.
- The position/layout behavior is stable in the tested scenario.

This validates the `INVISIBLE` approach for preserving layout slots in the user's tested feed scenario.

### Still pending

- The intermittent Favorite visibility issue has not yet been explicitly confirmed fixed in this test report; continue monitoring it during scrolling and video changes.
- Individual button positioning is still a planned feature, not implemented.

### Next implementation task

Design an in-app position editor on this experimental branch only, with independent X/Y offsets and reset controls for Like, Comment, Favorite and Share. Preserve native layout/translation baselines, apply offsets without changing measurement, and avoid modifying stable/private branches. Group the work into one controlled build after static review.


## 19. Feed action position editor prototype (2026-12-04)

Branch: `ultramod/ui-experiments`  
Target: TikTok 48.1.2 / UltraMod 1.1

### Implemented prototype

Added independent persisted X/Y offsets (in dp) for:
- Like
- Comment
- Favorite
- Share

The feed settings page now contains a "РАСПОЛОЖЕНИЕ КНОПОК" section. Each action opens an editor with X and Y numeric fields, Save and Reset controls. Values are limited to -200..200 dp; zero is the default.

The controller applies offsets to each verified component-local action container using `translationX` and `translationY`. It captures the view's original translations once, then computes each new position from that baseline plus the saved offset, avoiding cumulative movement. The existing visibility handling remains in place, and refresh reapplies both visibility and position.

### Build workflow note

Three automatic Actions runs were triggered because the three source files were committed separately:
- `47293912475` — settings fields only; intermediate snapshot.
- `47293917452` — settings plus controller; intermediate snapshot.
- `47293922844` — complete editor implementation; authoritative run.

Only run `47293922844` contains the complete feature and should be used for validation. The extra runs are an undesirable consequence of separate commits; future multi-file changes must be prepared as one commit before pushing.

### Validation status

At the time of this note, authoritative run `47293922844` is still in progress, currently downloading TikTok APKs. Compilation, patch application and device behavior are not yet confirmed. Do not distribute or treat this prototype as complete until the authoritative run succeeds and the offsets are tested on-device.

No stable/private branch was modified.


## 20. Visual drag editor prototype (2026-12-04)

Added an in-feed overlay editor on the experimental branch:
- Locates attached Like, Comment, Favorite and Share views.
- Displays draggable labels at their current screen positions.
- Dragging previews the corresponding component translation.
- Save persists X/Y offsets in dp; Cancel restores saved values; Reset stages zero offsets.
- Numeric X/Y controls remain for precise adjustments.

The editor requires registered, attached feed views. If opened without a visible feed, it displays an instruction toast. Compilation and device validation are still pending, including checking whether the settings surface and feed views remain attached at the same time. No stable/private branch was modified.


## 21. Hit-area and drag-target correction (2026-12-04)

User found that hidden Save/Share controls could still react when tapping the invisible icon's former location. The visibility implementation previously applied `INVISIBLE` to the inner resource-ID child only. That removes its pixels, but it does not guarantee that a click listener attached to the owning TikTok component root is disabled.

Correction committed on `ultramod/ui-experiments`:
- Continue resolving the expected child ID below the exact component root as a layout fingerprint.
- Register and control the owning component root rather than only the inner icon/container child.
- Hiding the component root with `INVISIBLE` should suppress its entire touch target while preserving its measured layout slot.
- Position offsets and visual-editor dragging now apply to the component root, so the component's clickable bounds should move with the icon and count instead of leaving the hit area behind.
- The same component-root rule applies to Like, Comment, Favorite and Share. Existing Avatar/Music root registrations already use their component roots.

Validation still required: successful build, then on-device checks for all six hide switches (including tapping each old icon location), and drag tests confirming that the tap area follows each of the four movable actions. This is a code-level correction, not yet a device-verified result.
