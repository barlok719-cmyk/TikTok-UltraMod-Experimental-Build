#!/usr/bin/env python3
"""Correlate a manual UltraMod View snapshot with a static APK report.
Streams large static reports; only structural View metadata is processed.
"""
import argparse
import json
import re
from pathlib import Path
import ijson

NODE_LINE = re.compile(r"^\s*(\d+)\s*\|\s*parent=(-?\d+)\s*\|\s*depth=(\d+)\s*\|\s*(.*?)\s*\|\s*id=([^/\s]+)/([^\s|]+)\s*\|\s*vis=([^\s|]+)")
HOOK_ID = re.compile(r"\bid=(0x[0-9a-fA-F]{8})/([^\s|]+)")


def parse_snapshot(path):
    source = Path(path).read_text(encoding="utf-8", errors="replace")
    metadata, nodes, hook_ids = {}, [], []
    for line in source.splitlines():
        if line.startswith("Time:"):
            metadata["time"] = line.split(":", 1)[1].strip()
        elif line.startswith("Activity:"):
            metadata["activity"] = line.split(":", 1)[1].strip()
        elif line.startswith("Root:"):
            metadata["root"] = line.split(":", 1)[1].strip()
        match = NODE_LINE.match(line)
        if match:
            index, parent, depth, view_class, rid, name, visibility = match.groups()
            nodes.append({"index": int(index), "parent": int(parent), "depth": int(depth),
                "class": view_class.strip(), "resource_id": None if rid == "NO_ID" else rid.lower(),
                "resource_name": name, "visibility": visibility})
        elif "elapsedRealtimeNs=" in line:
            match = HOOK_ID.search(line)
            if match:
                hook_ids.append({"resource_id": match.group(1).lower(),
                    "resource_name": match.group(2), "line": line.strip()})
    by_index = {node["index"]: node for node in nodes}
    for node in nodes:
        ancestors, parent, guard = [], node["parent"], 0
        while parent >= 0 and parent in by_index and guard < 20:
            item = by_index[parent]
            ancestors.append({"index": item["index"], "class": item["class"],
                "resource_id": item["resource_id"], "resource_name": item["resource_name"]})
            parent, guard = item["parent"], guard + 1
        node["ancestors"] = list(reversed(ancestors))
    return metadata, nodes, hook_ids


def read_report_header(path):
    with Path(path).open("rb") as stream:
        schema = next(ijson.items(stream, "schema"), "")
    with Path(path).open("rb") as stream:
        source = next(ijson.items(stream, "input"), {})
    schema = str(schema or "")
    if not schema.startswith("ultramod-inspector-static-"):
        raise ValueError(f"Unsupported static report schema: {schema}")
    return schema, source or {}


def build_correlation(snapshot_path, report_path, max_refs_per_id=100):
    metadata, nodes, hook_ids = parse_snapshot(snapshot_path)
    schema, report_input = read_report_header(report_path)
    nodes_by_id = {}
    for node in nodes:
        if node.get("resource_id"):
            nodes_by_id.setdefault(node["resource_id"], []).append(node)
    needed_ids = set(nodes_by_id) | {item["resource_id"] for item in hook_ids}
    resources, classes, refs_by_id = {}, {}, {}

    # Stream resource entries individually; do not load the 800+ MB report.
    with Path(report_path).open("rb") as stream:
        for item in ijson.items(stream, "archive.resource_table.entries.item"):
            rid = item.get("id", "").lower()
            if rid in needed_ids:
                resources[rid] = item

    # A single DEX record is processed at a time. Class and method metadata is
    # retained only for classes that actually reference one of the runtime IDs.
    with Path(report_path).open("rb") as stream:
        for dex in ijson.items(stream, "archive.dex.item"):
            dex_name = dex.get("name", "unknown.dex")
            refs_in_dex = []
            for ref in dex.get("resource_id_refs", []):
                rid = ref.get("resource_id", "").lower()
                if rid in needed_ids:
                    refs_in_dex.append((rid, ref))
            if not refs_in_dex:
                continue
            referenced_classes = {ref.get("class", "") for _, ref in refs_in_dex}
            for cls in dex.get("class_inventory", []):
                descriptor = cls.get("descriptor", "")
                if descriptor in referenced_classes:
                    classes.setdefault(descriptor, {"superclass": cls.get("superclass"), "methods": []})["methods"].extend(
                        method.get("name", "") for method in cls.get("methods", []))
            for rid, ref in refs_in_dex:
                refs_by_id.setdefault(rid, []).append({
                    "dex": dex_name, "class": ref.get("class", ""),
                    "method": ref.get("method", ""), "resource_name": ref.get("resource_name", ""),
                    "code_unit_offset": ref.get("code_unit_offset"),
                    "dex_byte_offset": ref.get("dex_byte_offset")})

    findings, seen_ids = [], set()
    for rid, runtime_nodes in nodes_by_id.items():
        seen_ids.add(rid)
        refs = refs_by_id.get(rid, [])
        refs.sort(key=lambda item: (0 if "comment" in item["class"].lower() else 1,
            item["dex"], item["class"], item["method"], item["dex_byte_offset"] or 0))
        candidates = []
        for ref in refs[:max_refs_per_id]:
            cls = classes.get(ref["class"])
            if "comment" in ref["class"].lower():
                confidence = "comment-named-class-and-resource-id"
            elif "comment" in ref["method"].lower():
                confidence = "comment-named-method-and-resource-id"
            else:
                confidence = "resource-id-reference-only"
            candidates.append({**ref, "confidence": confidence,
                "class_superclass": cls.get("superclass") if cls else None,
                "declared_methods": sorted(set(cls.get("methods", []))) if cls else []})
        findings.append({"resource_id": rid, "runtime_resource_name": runtime_nodes[0].get("resource_name"),
            "static_resource": resources.get(rid), "runtime_nodes": runtime_nodes,
            "dex_reference_count": len(refs), "dex_references_truncated": len(refs) > max_refs_per_id,
            "dex_candidates": candidates})
    for hook in hook_ids:
        rid = hook["resource_id"]
        if rid not in seen_ids:
            refs = refs_by_id.get(rid, [])
            findings.append({"resource_id": rid, "runtime_resource_name": hook["resource_name"],
                "static_resource": resources.get(rid), "runtime_nodes": [], "hook_event": hook["line"],
                "dex_reference_count": len(refs), "dex_references_truncated": len(refs) > max_refs_per_id,
                "dex_candidates": refs[:max_refs_per_id]})
            seen_ids.add(rid)
    return {"schema": "ultramod-inspector-runtime-correlation-v1",
        "snapshot": {"file": Path(snapshot_path).name, **metadata, "node_count": len(nodes), "hook_id_count": len(hook_ids)},
        "static_report": {"file": Path(report_path).name, "schema": schema,
            "apk": report_input.get("file"), "sha256": report_input.get("sha256")},
        "findings": findings,
        "limitations": [
            "A DEX resource-ID literal is a static reference, not proof that its method ran or created the runtime View.",
            "A resource ID can be reused by unrelated screens; ancestry and class names are corroborating evidence, not definitive ownership.",
            "Indirect resource loads may not appear in the static resource-ID scan.",
            "The runtime snapshot is structural only; no view text, tags, listeners, messages, account data, or network data are processed."]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("snapshot", type=Path)
    parser.add_argument("report", type=Path)
    parser.add_argument("--out", type=Path, default=Path("runtime-correlation"))
    parser.add_argument("--max-refs-per-id", type=int, default=100)
    args = parser.parse_args()
    if args.max_refs_per_id < 1:
        parser.error("--max-refs-per-id must be at least 1")
    result = build_correlation(args.snapshot, args.report, args.max_refs_per_id)
    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "correlation.json").write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    lines = ["# UltraMod Inspector — runtime/static correlation", "",
        f"Snapshot: {result['snapshot']['file']}", f"Time: {result['snapshot'].get('time', 'unknown')}",
        f"Activity: {result['snapshot'].get('activity', 'unknown')}", f"Runtime nodes: {result['snapshot']['node_count']}",
        f"Static APK: {result['static_report'].get('apk', 'unknown')}",
        f"APK SHA-256: {result['static_report'].get('sha256', 'unknown')}", ""]
    for item in result["findings"]:
        lines += [f"## {item['resource_id']} — {item.get('runtime_resource_name', 'unknown')}",
            f"- Static resource entry: {item.get('static_resource')}",
            f"- DEX resource references: {item['dex_reference_count']}"]
        for node in item.get("runtime_nodes", []):
            lines.append(f"- Runtime node: #{node['index']} {node['class']} ({node['visibility']})")
            for ancestor in node.get("ancestors", []):
                lines.append(f"  - ancestor #{ancestor['index']}: {ancestor['class']} {ancestor['resource_id'] or 'NO_ID'}/{ancestor['resource_name']}")
        if item.get("hook_event"):
            lines.append(f"- Hook event: {item['hook_event']}")
        for ref in item.get("dex_candidates", []):
            lines.append(f"- {ref.get('dex')} {ref.get('class')}.{ref.get('method')} — {ref.get('confidence', 'resource-id-reference-only')} @ {ref.get('dex_byte_offset')}")
        if item.get("dex_references_truncated"):
            lines.append("- Additional DEX references omitted by per-ID limit.")
        lines.append("")
    lines += ["## Limitations", *[f"- {value}" for value in result["limitations"]], ""]
    (args.out / "correlation.md").write_text("\n".join(lines), encoding="utf-8")
    print(f"Runtime/static correlation written to {args.out.resolve()}")
    print(f"Runtime nodes: {result['snapshot']['node_count']}; correlated IDs: {len(result['findings'])}")
    print("Static references are candidates only; runtime execution is not inferred.")


if __name__ == "__main__":
    main()
