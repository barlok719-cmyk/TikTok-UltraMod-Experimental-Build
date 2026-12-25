# UltraMod Inspector (prototype)

A separate diagnostic subsystem. It must not alter existing UltraMod features or run continuously in normal mode.

## Stage 1: static APK inventory

Run:

    python tools/ultramod_inspector/inspect_apk.py path/to/tiktok-ultramod.apk --out inspector-report

The read-only standard-library script records APK SHA-256, archive entries, DEX files, native libraries, manifest format/package when text XML, resource paths, and marker strings grouped by comments, LIVE, branding, feed, ads, interactions, navigation, network and settings. It exports JSON and Markdown.

A marker match is only a lead. This first stage does not fully decode binary Android XML/resource tables, reconstruct DEX control flow, or prove runtime execution.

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
