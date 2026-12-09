# TikTok 48.1.2 — feed theme attribution (read-only)

## Source identity

- Branch: `ultramod/ui-experiments`
- Existing APK: `Tik-Tok Ultra Mod 1.2.apk`
- SHA-256: `76770f260ff7259e18d1c02f842ec63a163b503d2e920262ba79d0e0c7815ade`
- Inventory run: `48183509043`
- Artifact: `16226913873`
- This investigation is resource-only. No APK was rebuilt or modified.

## Confirmed theme structure

The decoded `res/values/styles.xml` contains two substantial palette styles:

- `@style/za`, parent `@style/zf`: dark/video-overlay palette. It directly defines a large set of palette slots (for example `ev=#ffffffff`, `ew=#e6ffffff`, `ey=#80ffffff`, `f0=#ff161823`) and overrides many inherited slots.
- `@style/zb`, parent `@style/zh`: light palette. It defines a parallel set of slots, including `ev=#ffffffff`, `ew=#e6ffffff`, `ey=#80ffffff`, and `f0=#ff161823`, while changing surface/neutral slots such as `bo`, `bs`, `by`, `c0-c9`, `p1`, and others.
- `@style/zk` duplicates the light-side palette values relevant to the feed overlay and is the parent of `@style/y7`.
- `@style/y3` inherits `@style/za`; `@style/y7` inherits `@style/zk`; `@style/y2` inherits `@style/z_`.
- `@style/hm` does **not** define a color palette. It only sets `eb=true`. Treating it as the main color theme would be incorrect.

There is a naming collision in the compiled resource namespace: `za`/`zb` also appear as reference attributes in `attrs.xml`, with separate `<item name="za">@style/x5</item>` and `<item name="zb">@style/yl</item>` entries in style definitions. For this investigation, `@style/za` and `@style/zb` refer to the explicit style blocks, not those attribute aliases.

## Confirmed feed layout usage

The retained layout XML files show the following concrete assignments:

| Layout | Theme / color usage observed |
|---|---|
| `b_w.xml` | Feed interaction rail. Several icon/text views use `?f0`, `?ev`, `?ey`, `?a0d`; two child views use `@style/y7`. |
| `b_x.xml` | Description / translation-related row. Uses `@style/hm`, `@style/y3`, text colors `?ew`, `?a0g`, `?ey`, `?ev`, and icon colors `?a2q`, `?ey`. |
| `b_v.xml`, `b_y.xml`, `ba1.xml`, `ba5.xml` | Interaction containers use `@style/hm`; `ba5.xml` also has an icon using `?a15`. |
| `ba9.xml` | Author/title metadata. Uses `?ev`, `?ey`, `?a2r`, shadow attributes `?a07`, and two child views with `@style/y2`. |
| `ba_.xml` | Description/metadata row. Uses `?ev`, `?a0_`, `?a2b`, plus a child icon with `@style/y3`. |
| `b9m.xml`, `b9y.xml` | Share-related icon layouts; icon colors are selected through `?a15` and `?a2y`. |

## What the evidence supports

1. TikTok 48.1.2 has a real TUX theme-attribute layer in the feed. Colors are resolved through themed attributes rather than being exclusively hardcoded in individual feed classes.
2. `y3` and `y7` are useful investigation points because they are explicit theme overlays used by feed subviews and inherit from palette styles.
3. `ev`, `ew`, and `ey` are color attributes whose palette values are explicitly present in the dark/light style families. In the observed video-overlay layouts these resolve to white with different opacity levels; simply changing these three would recolor only a narrow set of foreground elements.
4. `a0g`, `a2q`, `a2r`, `a0d`, `a0_`, `a2b`, `a07`, `a15`, and `a2y` are reference attributes, not direct color literals. Their target chain must be resolved before editing them.
5. `hm` is a behavior/theme wrapper flag, not the palette root.
6. The palette styles contain many neutral and semantic slots. A global replacement of all white/black/grey values would affect unrelated screens and states; it is not a safe first patch.

## Recommended controlled prototype

Do not add a global `setTextColor`/`setBackgroundColor` hook and do not recolor every neutral ARGB value.

The next safe experiment should be a **resource-only, opt-in prototype** that changes a deliberately small set of semantic slots inside the feed overlay styles, while leaving base `za`/`zb` palettes and all other app themes untouched:

- First resolve the full reference chain for `a0g`, `a2q`, `a2r`, `a0d`, `a0_`, `a2b`, `a07`, `a15`, and `a2y` under `y2`, `y3`, and `y7`.
- Check all APK resource references to `y2`, `y3`, and `y7` before changing them; the extracted feed layouts are only the confirmed examples, not proof that these styles are feed-exclusive.
- Prefer a new isolated experimental style overlay or cloned style, if the compiled-resource tooling can preserve style parent/attribute mappings. If it cannot, stop and use a narrowly scoped runtime view-context experiment instead.
- Validate the resulting resource table and compare screenshots of feed rail, description, author metadata, and share controls before considering any APK build for user testing.

## Current status

- Theme hierarchy: partially resolved and documented.
- Feed usage: confirmed in retained XML.
- Full reference chains for all icon attributes: not yet resolved.
- Safe modification point: candidate only; not yet proven exclusive to the feed.
- Runtime theme switching: not implemented.
- APK patch/build: not performed.


## Follow-up: global usage audit and resolved attribute values

Inventory run `48195807241` (artifact `16233207971`) scanned all decoded XML files for references to `y2`, `y3`, `y7`, and `hm`. It verified the same APK SHA-256 listed above.

| Style | XML files with references | Reference count |
|---|---:|---:|
| `y2` | 35 | 37 |
| `y3` | 152 | 200 |
| `y7` | 30 | 36 |
| `hm` | 28 | 30 |

This proves that none of these four styles is feed-exclusive. In particular, directly editing `y3` or `y7` in place is unsafe for a feed-only theme.

### Resolved icon/text attribute chain

The resource style definitions resolve the previously listed reference attributes through the inherited palette styles:

| Attribute used by feed layouts | Dark-family value via `zf` → `a_g` | Light-family value via `zh` |
|---|---|---|
| `a0g` | `?agr` → `#dbffffff` | `?aw3` → `#bfffffff` |
| `a2q` | `?aj1` → `#e5ffffff` | `?ayc` → `#a6000000` |
| `a2r` | `?aj2` → `#d9ffffff` | `?ayd` → `#7a000000` |
| `a0d` | `?ago` → `#ffffffff` | `?aw0` → `#ffffffff` |
| `a0_` | `?agk` → `#8a333333` | `?avw` → `#4d333333` |
| `a2b` | `?aim` → `#bd000000` | `?axy` → `#33000000` |
| `a07` | `?agh` → `#80000000` | `?avt` → `#40000000` |
| `a15` | `?ahf` → `#ffb50030` | `?awr` → `#ffb50030` |
| `a2y` | `?aj9` → `#ffff939c` | `?ayk` → `#ffe10543` |

Note: these are the values present in the named style definitions in this APK, not a guarantee that every runtime context selects the same parent. The styles `a_d` and `a_e` also define alternate values for several accent slots, so runtime theme selection and inheritance must be respected.

The direct text attributes `ev`, `ew`, and `ey` remain `#ffffffff`, `#e6ffffff`, and `#80ffffff` in the relevant palette styles. They are overlay foreground colors, not a complete general text palette.

### Updated conclusion

- The attribute chain is now resolved for the nine named icon/shadow attributes at the resource-style level.
- The broad usage audit rules out direct in-place edits to `y2`, `y3`, `y7`, and `hm` for a feed-only feature.
- A global palette edit would also change unrelated surfaces and is not an acceptable prototype.
- The next implementation candidate is to clone the required theme overlay styles and redirect only the specific feed layout nodes to the clones. Before attempting this, inspect all layout attributes and resource references for the relevant feed nodes and verify whether the APK resource tooling can safely add styles without renumbering or breaking existing references.
- No patch, APK rebuild, or runtime switch has been implemented.
