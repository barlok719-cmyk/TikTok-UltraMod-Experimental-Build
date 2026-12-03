# UltraMod UI experiments

## Safety boundary

This work lives only on `ultramod/ui-experiments`, branched from the verified public build commit
`bf59d51b705214b387bc0a00457d2fa71ad08404`. It does not modify `main`,
`prototype`, or `ultramod/experimental-full-build`.

The workflow on this branch is configured to upload a test APK artifact only. It does not create
a GitHub Release for this branch. No changes are merged into the working branch automatically.

## First experiment: individual feed action buttons

The first prototype adds independent switches for:

- Like button and count
- Comment button and count
- Favorite button and count
- Share button and count
- Creator avatar
- Music disc

The switches are added to UltraMod settings under the existing feed page. They are intended for
the main feed activity only. Reordering controls, opened-video pages, comments, and LIVE are not
part of this first prototype.

## TikTok 48.1.2 resource check

The public build workflow's resource-table artifact for the verified TikTok 48.1.2 build was
downloaded and inspected. The following resource IDs were present in the merged original APK:

- Action rail container: `lkv`
- Avatar: `ifn`
- Like: `gf_`; count row/text: `gfb`, `gfa`
- Comment: `ex0`; count row/text: `er0`, `eqz`
- Favorite: `ie6`; count row/text: `id5`, `id4`
- Share: `wjj`; count row/text: `wfq`, `wfp`
- Music disc: `pss`

The experimental workflow repeats this check against the APK being built. If any required ID is
missing, the workflow fails before patching rather than producing an APK with unverified anchors.

These names were cross-checked against the public HushFeed implementation
([VideoOverlayHider.java](https://github.com/SysAdminDoc/HushFeed/blob/main/extensions/tiktok/src/main/java/app/morphe/extension/tiktok/feed/VideoOverlayHider.java)).
HushFeed documents GPLv3. No HushFeed source file is copied into UltraMod; this prototype uses the
resource names as reference data and implements its own small visibility controller.

## Follow-up fix after the first device test\n\nThe first APK displayed all six switches but none of them hid a control. The initial implementation required the `lkv` rail container and therefore could miss controls when the runtime hierarchy differed. The controller was changed to scan the full activity content tree and match each target ID independently, including music outside the rail. It also logs the number of resolved IDs, matched views, and hidden views under the `UltraMod-FeedUI` tag. It no longer silently swallows all errors.\n\n## Validation still required

Static resource-table presence is not proof that every view keeps the same runtime role. The
test APK must be checked on-device for:

1. The patch applies to TikTok 48.1.2 without a failed-patch warning.
2. Each switch hides only its intended control and its count.
3. Only the resource-ID targets are hidden in this pass; wrapper collapsing is intentionally deferred until the exact parent-child layout is confirmed on-device.
4. Turning a switch off restores the native layout.
5. Swiping through several videos does not make hidden controls reappear.
6. TikTok remains usable and no unrelated pages lose their controls.

Do not merge this branch into the working build until those checks pass.
