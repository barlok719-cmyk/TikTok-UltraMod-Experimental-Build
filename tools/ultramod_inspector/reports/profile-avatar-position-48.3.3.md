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
