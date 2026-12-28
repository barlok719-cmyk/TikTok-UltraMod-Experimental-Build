# TikTok 48.3.3 — profile avatar repositioning investigation

Date: 2026-12-27  
Inspector workflow run: [#52052281955](https://github.com/barlok719-cmyk/TikTok-UltraMod-Experimental-Build/actions/runs/52052281955)  
Branch: `ultramod/inspector-prototype`  
Scope: static DEX/Smali inspection only. No TikTok feature patch was added.

## Findings

### 1. A real long-press path exists on the profile avatar

In `com.ss.android.ugc.aweme.avatar.ui.AvatarDelegate`, the generic avatar component installs a `View.OnLongClickListener` on its `AvatarComponentView`. The listener is `LX/0JAr`.

`LX/0JAr.onLongClick(View)`:
- retrieves the callback registered for action ID `3` from `AvatarComponentView.LIZLLL(3)`;
- invokes that callback if present;
- then returns the component's `LJ()` result.

The own-profile assembler `com.ss.android.ugc.profile.business.avatar.MyProfileAvatarAssem` registers action ID `3` in `Et()`, but only when `LX/07iL.LJI()` returns true. Its callback maps to `ACListenerS124S0100000_34_I1.onClick$109`.

That callback:
- records the action as `long_press` through `ProfileAvatarAssem.zu("long_press")`;
- captures the avatar's screen rectangle through `ProfileAvatarAssem.Zu()`;
- runs the existing avatar animation/callback path through `Fu(...)`;
- calls `Au()`, whose visible code records `profile_badge_click` when the active PERSON avatar business is the matching social-avatar/badge type.

This confirms an actual own-profile avatar long-press handler and a conditional registration gate. It does **not** show a left/center/right layout editor.

### 2. What the nearby navbar candidates actually do

`ProfileNavBarCenterComponent` attaches its touch listener to the `TuxNavBar` itself, not to the profile avatar. Its methods deal with navbar layout/centering and avatar-height notifications.

`ProfileNavbarAvatarProtocol` creates a 32dp avatar view identified as `nav_bar_center_avatar`, loads the profile avatar image, and registers a click listener. This is a small navbar avatar, not the large profile-header avatar positioning UI.

### 3. Drag/drop and three-position editor evidence

In the retained Smali candidates from this run, the drag-related callsites found were unrelated (an image-edit thumbnail drag callback and a generic track-drag listener). No drag callsite was connected to `AvatarDelegate`, `MyProfileAvatarAssem`, `ProfileAvatarAssem`, or `ProfileNavBarCenterComponent`.

The inspected profile/avatar paths did not expose:
- three selectable avatar positions;
- left/center/right position state or enum;
- a drag target/drop callback for moving the profile avatar;
- a corresponding AB key or server-config field.

This is a negative result for the inspected code paths, not proof that no such code exists anywhere in the APK. The workflow's Smali excerpt is candidate-focused and bounded.

## Conclusion

TikTok 48.3.3 contains a genuine, conditionally registered long-press action on the user's own profile avatar. The code path is associated with existing avatar/badge/social-avatar behavior and animation, not with the described three-position profile-header editor.

**Do not enable or patch this long-press path as an avatar-position feature.** There is no verified flag to flip and no verified implementation of the three-position editor in the examined classes.

## Next investigation

To raise confidence, extend the Inspector's full-DEX index/search to cover:
1. every class that references `MyProfileAvatarAssem` and `ProfileAvatarAssem`;
2. all drag/touch listener implementations and their callers across all 59 DEX files;
3. string/resource/config references containing profile-header layout, alignment, and position terminology;
4. AB/config accessors invoked by profile-header assembly.

Keep all work on `ultramod/inspector-prototype`. Do not modify `ultramod/48.3.3-port` unless separately authorized.


## Full-DEX cross-reference audit — run #52064231562

- Static Inspector run [#52064231562](https://github.com/barlok719-cmyk/TikTok-UltraMod-Experimental-Build/actions/runs/52064231562) completed successfully; both validation and inspect jobs passed. The audit artifact is ultramod-inspector-report (ID 17957688565).
- The inspected APK is Tik-Tok Ultra Mod 1.4.apk, SHA-256 f4981ed2c6fbe6d07ecf0429215f08083845770dda98c3d8f69bee587143f9c5, with 59 DEX files.
- The first cross-reference pass indexed 8,191 lexical class candidates, 230,497 invoke edges, and 754 resource-name candidates. It returned zero resource-string candidates. These counts are candidate volume, not 8,191 relevant profile classes or 230,497 avatar-related calls: the initial regex deliberately overmatches generic method names such as getPosition, onTouchEvent, and dispatchTouchEvent. Treat this pass as a broad discovery index, not a finished semantic call graph.
- Named class inventory again includes AvatarComponentView (classes11/16), AvatarDelegate (classes50), MyProfileAvatarAssem (classes30), OtherProfileAvatarAssem (classes10), and ProfileNavBarCenterComponent (classes6).
- The named ProfileNavBarCenterComponent callsites are concentrated in its own navbar layout/touch methods and callbacks; they do not establish a profile-header avatar-position editor. The audit did not produce evidence of a left/center/right state, three drop targets, or an avatar-specific drag/drop callback.
- The report's per-DEX edge cap is 12,000. Since the broad pass generated many generic matches, absence of a match in this output must not be used as proof of absence from the APK.
- Next: tighten the scanner to exact profile-avatar class references and gesture-specific method names, then inspect the small set of matching method bodies and config accessors. No runtime patch was added. Stable branch remains untouched.


## Follow-up verification against test APK #52064144619

- Re-opened the uploaded APK artifact (artifact ID 17965985812) and independently calculated its SHA-256: `b2c8b6e8e3b05fce3683f8315a48103bc1d100897aad88b7e87f7890deb1a56c`.
- Scanned string tables and defined members across all 59 DEX files in this APK. The only exact `profile_avatar_layout_*` strings are `profile_avatar_layout_fixed_location` and `profile_avatar_layout_new`, both in `classes47.dex`.
- Decoded their registration in `LX/01Gb;.LIZJ`: `profile_avatar_layout_fixed_location` maps to resource `0x7f0d19d4` (`res/b/euz.xml`); `profile_avatar_layout_new` maps to `0x7f0d19d5` (`res/b/ev0.xml`). The XMLs are retry/error and skeleton-state layouts (including `retry_error` and `TuxSkeletonLayout`), not a three-position editor or three drop targets.
- `HeaderAvatarMyComponent.Ut` selects between those two resources through `LX/0Kbs.LIZ()`. Tracing its backing delegate `LX/0Kbt` resolves the configuration key to `profile_thoughts_shrink_op`; this is not a left/center/right avatar-position flag.
- The exact `avatarPosition` field is owned by `UpvotePublishMobParam` (duplicated in several DEX files), so it belongs to Upvote event metadata, not the profile-header layout.
- `ACTION_DRAG_START` and `ACTION_DRAG_DROP` are emitted by `LX/01CX;.LJ`, a generic accessibility-action constants/list method. The decoded `View.startDragAndDrop` and `View.startDrag` callsites are `LX/00BL;.LIZ` (classes46.dex) and `LX/02h3;.invoke` (classes53.dex); neither is a profile-avatar class or a call from the avatar assembly path.
- This follow-up therefore resolves the apparent promising strings as unrelated layout-state/telemetry/accessibility references. It still finds no left/center/right state, position selector, avatar-specific drag/drop handler, or verified AB key for the requested editor.
- Conclusion for this APK: **there is no verified native three-position avatar editor to enable**. Do not patch the long-press handler or the profile-avatar placeholder layouts as a substitute. This remains a static APK conclusion; it cannot rule out a server-delivered implementation or a different future TikTok build. No runtime patch was added and the stable branch was not changed.
