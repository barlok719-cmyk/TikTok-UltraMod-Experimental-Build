# UltraMod Inspector (prototype)

A separate diagnostic subsystem. It must not alter existing UltraMod features or run continuously in normal mode.

## Stage 1: static APK inventory

Run:

    python tools/ultramod_inspector/inspect_apk.py path/to/tiktok-ultramod.apk --out inspector-report

The read-only standard-library script records APK SHA-256, archive entries, DEX files, native libraries, manifest format/package when text XML, resource paths, and marker strings grouped by comments, LIVE, branding, feed, ads, interactions, navigation, network and settings. It exports JSON and Markdown.

A marker match is only a lead. This first stage does not fully decode binary Android XML/resource tables, reconstruct DEX control flow, or prove runtime execution.

## Current static resource decoding

The static analyzer parses Android `resources.arsc`, including package IDs/names, type and key string pools, resource IDs, entry names, configuration bytes, and simple values (including string and reference values). Package header offsets follow the Android `ResTable_package` layout. It also parses binary and textual `AndroidManifest.xml` and resource XML files into bounded element/attribute indexes, and resolves XML attribute resource IDs to decoded resource names where possible. It supports standard, sparse, and compact 16-bit entry-offset tables and caps decoded entries to keep reports bounded. This makes resource IDs searchable and creates the first side of the later DEX/UI correlation layer.

The XML index records element and attribute structure, not a fully reconstructed Android UI tree. Complex/bag resource values and human-readable configuration qualifiers are not fully resolved, and static references do not prove runtime usage.

## Architecture

| Module | Responsibility |
|---|---|
| Static APK inventory | ZIP, manifest, resource and DEX metadata |
| Resource index | Decode resource table/XML and map IDs to names |
| DEX graph | Class/method references, call graph and fingerprints |
| Runtime UI inspector | Opt-in View/Compose lifecycle snapshots |
| Event tracer | Trace selected feature entry points and outcomes |
| Network metadata | Timing and host/status only; never bodies, headers, cookies or tokens |
| Version diff | Compare inventories and changed symbols/resources |
| Patch validator | Check patch fingerprints and hook calls in final DEX |
| Report generator | Evidence provenance and confidence in JSON/Markdown |

## Runtime safeguards

Runtime mode is a later phase and must be OFF by default, explicitly enabled, bounded and local-only. Use a capped ring buffer, sampling and per-category switches. No continuous full-tree polling. Never collect credentials, message text, account identifiers, precise location, request/response payloads, or transmit diagnostics. Label results as observed, inferred or not observed. If the inspector fails, it must leave TikTok and production feature handlers unchanged.

## Phases

1. Static foundation (this commit).
2. Binary resource decoding and method-level DEX graph.
3. Opt-in runtime UI metadata with lifecycle-aware capture.
4. Feature tracing for branding, feed actions, LIVE and other feature families.
5. Version comparison and patch validation.
6. Integration into UltraMod settings only after independent tests.

Acceptance: production patches remain untouched; static analysis works without device access; runtime collection is opt-in and bounded; reports include build hashes; CI never claims runtime success.

## Validation rerun

A push to this prototype branch runs the isolated syntax and synthetic-APK smoke tests. This note also records the validation-trigger commit; it does not change production code or enable runtime instrumentation.

### DEX class index

The analyzer also reads DEX type IDs, class definitions, class-data items and method IDs to list selected class descriptors with declared method names. This is stronger than string-only matching, but it still does not decode instruction bodies, resolve complete call graphs, or prove that a method executes at runtime. Class-definition results and string/reference hits must be kept distinct.

The report also indexes DEX method-ID references owned by selected target classes. These are symbolic references from a DEX file, not proof of an executed invoke instruction; instruction-body decoding and call-site verification remain a later stage.


## Stage 3 prototype: live runtime View inspector

The extension now contains an opt-in, manual runtime inspector at
`app.revanced.extension.tiktok.inspector.RuntimeInspector`.

- Enable it from **Настройки UltraMod → Дополнительно → UltraMod Inspector (эксперимент)**.
- Return to the TikTok feed. A small `UM · СНИМОК` control appears over the active TikTok screen.
- Tap it to capture the current Android View hierarchy and show/copy the report.
- The most recent report is stored only in the app's private files directory at
  `files/ultramod-inspector/last-view-tree.txt`; the settings page can reopen it.
- Long-press the floating control to disable the inspector. It can also be disabled from settings.

The snapshot is manual (no polling or continuous tree traversal), capped at 500 nodes
and depth 10. It records class names, resource ID/name, visibility, local bounds,
clickable/long-clickable/focusable/enabled flags, child counts, parent indices and
the host Activity class. It deliberately does not read or export view text,
content descriptions, arbitrary tags, accessibility text, listeners, account data,
messages, precise location, network traffic or request data. It does not transmit
anything. The feature is OFF by default and is isolated from feed/production handlers.

This is the first live layer, not a complete runtime reverse-engineering system:
it provides a structural map of the currently visible Android View tree. It does
not yet reveal private listener implementations, Compose semantics, native event
dispatch internals, or prove that a particular business callback ran. Those require
separate opt-in, bounded instrumentation stages.

## Next implementation stages

1. **Runtime component/event map:** explicit probes at selected patch entry points;
   record only owner/method labels, invocation count and monotonic timestamp.
2. **Resource correlation:** resolve runtime View IDs against decoded APK resource
   tables and map each node to DEX classes/method references.
3. **Version diff:** compare runtime snapshots, resources, DEX fingerprints and callsites
   across TikTok versions; retain provenance and confidence for every match.
4. **Patch workbench reports:** export a compact JSON/Markdown evidence bundle that
   points directly to likely classes, methods, resource IDs and callsites for a new mod.
5. **Optional Compose/native adapters:** add only after separate profiling and bounded
   tests; never run whole-tree polling in normal TikTok use.

The build/validation workflow for this prototype compiles the extension without
building, signing, publishing or installing a TikTok APK.


### Binary XML and resource correlation

The current report schema is `ultramod-inspector-static-v4`. The analyzer indexes `AndroidManifest.xml` and up to 25,000 `res/**/*.xml` files, extracting element names, attribute names, typed values, and resource IDs. XML attribute resource IDs are linked to `resources.arsc` names when the ID is present in the decoded table. This is static metadata only; runtime UI visibility and actual event execution remain separate evidence.

## Complete static indexes and version comparison

The v4 analyzer indexes all DEX class definitions and their declared direct/virtual methods (descriptor, superclass, source file, access flags, method ID, and code-item offset). It also adds a bounded cross-class invoke-edge index across DEX files. The existing focused callsite list remains separate so targeted UltraMod hook evidence is not confused with the broader graph. The graph is static: an invoke instruction is not proof that the runtime path executes.

The analyzer writes these indexes into `report.json` alongside decoded resources/XML. Per-DEX caps are used to keep malformed or unusually large inputs bounded; consult the report's schema and limits before treating it as exhaustive.

Use the version comparator:

    python tools/ultramod_inspector/compare_reports.py old-report/report.json new-report/report.json --out inspector-diff

It compares resource IDs/names/values, defined classes and declared methods, XML file structure, and invoke-edge pairs. The output is `diff.json` and `diff.md`. It compares static APK reports, not runtime behavior.


## Isolated test APK workflow

The dedicated workflow `.github/workflows/ultramod-inspector-build.yml` builds a TikTok 48.3.3 test APK from `ultramod/inspector-prototype` and uploads it as a workflow artifact. It is separate from the production patcher workflow and has no GitHub Release step or repository write permission. Its final-APK check also verifies that the `RuntimeInspector` DEX class and the `initialize`, `recordHook`, and `appendHookEvents` methods are present.

After a successful test build, the static Inspector workflow is triggered through `workflow_run` and analyzes the produced APK artifact automatically. The APK still requires installation and manual on-device verification; CI presence checks do not prove runtime behavior.


### DEX resource-ID correlation (v5)

The analyzer now scans DEX `const/4`, `const/16`, `const`, and `const/high16` instructions for literal values matching decoded Android resource IDs. Each hit is associated with its defining class/method and bytecode offset, then resolved to the resource package/type/name where available. The version comparator includes added/removed DEX resource references. This is a static constant scan; resources loaded indirectly through fields, reflection, generated mappings or runtime code paths may not appear.


The 48.3.3 baseline contains 18,323 resource XML files. The current XML cap is 25,000, so this APK's XML index can be complete; the report records the total and an explicit truncation flag for larger APKs. Resource paths are capped at 50,000 entries. DEX resource-ID literal scanning links code constants to decoded resource names, and the report comparator includes these references.


## Runtime snapshot ↔ static APK correlation

Use the correlation tool after exporting a manual RuntimeInspector snapshot and obtaining the matching APK's static `report.json`:

    python tools/ultramod_inspector/correlate_runtime.py path/to/view-tree.txt path/to/report.json --out runtime-correlation

It groups runtime nodes by resource ID (preserving multiple visible/off-screen instances), attaches their parent chains, resolves each ID through `resources.arsc`, and lists DEX classes/methods containing the same resource-ID literal. Comment-named classes are ranked first as leads. The tool emits `correlation.json` and `correlation.md`.

A match is a candidate, not proof that the DEX method created the View or executed. Reused IDs, inherited layouts and indirect resource loads require further confirmation. The tool processes structural metadata only and does not read view text, tags, listeners, messages, account data or network data. Unit tests run in the isolated Inspector validation workflow.


The runtime/static correlation command streams the large JSON report using `ijson` rather than loading the full report into RAM. Install it with `python -m pip install ijson` before running the command.


## Verified comment-panel runtime probe (TikTok 48.3.3)

The 2026-12-26 open-panel snapshot identifies this parent chain:

`gar (0x7f0a18b9) → gq0 (0x7f0a1aed) → wk3 (0x7f0a6fa0) → rf9 (0x7f0a5430) → k8j (0x7f0a2da6)`.

The source-Dex diagnostic artifact from test build #51932873940 contains
`CommentServiceImpl.LJLIIIL(Landroid/content/Context;)Ljava/lang/Integer;`.
Its bytecode obtains `DefaultCommentPageContainerFragment`, checks
`isShowing()`, gets the fragment View, resolves `0x7f0a2da6` (`k8j`),
and reads that View's height/window position. This is stronger evidence than
a resource-ID match alone: the named comment service method directly resolves
the same inner panel body observed in the runtime hierarchy.

The isolated patch now inserts a single observation call immediately after that
`findViewById` result. The patch fails closed unless the method signature is
exact and the lookup is the verified `k8j` resource ID. The extension records
only the hook label and View class/resource ID/attached/visibility metadata when
Inspector is enabled. It does not change panel behavior, read text or tags, or
run when Inspector is disabled. The hook observes the panel content view when
TikTok calls this geometry method; it does not claim to trace every comment
event or prove that this method constructs the panel.

The temporary feed-comment hierarchy diagnostic was also tightened so it no
longer exports arbitrary keyed-tag values.


## Snow overlay experiment (TikTok 48.3.3)

The isolated branch `ultramod/snow-overlay-experiment` adds a separate, optional
snow effect. It uses a single Choreographer frame callback and a bounded particle
set (16 / 28 / 42 flakes for light / normal / dense modes). Each flake has its
own speed, sway, and fade height; it fades out at a randomized point around the
upper-to-middle portion of the screen. The transparent drawing layer is
non-clickable; only the small floating snow button receives touch input.

The floating button opens a compact panel with an on/off switch and three
intensity modes. The separate **UltraMod → Дополнительно → Снежный эффект**
master switch removes both the effect and its floating button. Settings are
stored locally using the existing persistent Setting classes.

Both SnowOverlay and RuntimeInspector are initialized by a dedicated extension
hook on TikTok `MainActivity.onCreate`. Previously RuntimeInspector was only
initialized when the UltraMod settings activity opened; that explains why its
floating button could be missing after a process restart. The new startup hook
is checked in the final signed APK by the isolated build workflow.

CI presence checks do not prove that the visual effect is smooth on a device or
that every TikTok screen keeps the expected touch dispatch. Device verification
is still required for scrolling, tapping feed controls, activity transitions,
rotation, app background/resume, and process restart. The feature remains
isolated from `ultramod/48.3.3-port`.
