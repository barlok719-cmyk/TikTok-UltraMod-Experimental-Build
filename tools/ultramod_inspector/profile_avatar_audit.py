#!/usr/bin/env python3
"""Build a focused profile/avatar/drag audit from the static Inspector report."""
import argparse
import json
import re
from pathlib import Path

CLASS_RE = re.compile(r"avatar|profile|header|navbar|nav_bar|drag|gesture|touch|position|alignment", re.I)
METHOD_RE = re.compile(r"avatar|profile|header|navbar|drag|gesture|touch|long.?click|position|align|drop", re.I)
TEXT_RE = re.compile(r"avatar|profile|header|navbar|nav_bar|drag|gesture|touch|long.?click|position|alignment|align|drop|profile.?header", re.I)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("report", type=Path)
    ap.add_argument("--out", type=Path, default=Path("profile-avatar-audit"))
    args = ap.parse_args()
    data = json.loads(args.report.read_text(encoding="utf-8"))
    dex = data.get("archive", {}).get("dex", [])
    classes = []
    edges = []
    for item in dex:
        dex_name = item.get("name", "?")
        for cls in item.get("class_inventory", []):
            desc = cls.get("descriptor", "")
            methods = [m.get("name", "") for m in cls.get("methods", [])]
            hits = [m for m in methods if METHOD_RE.search(m)]
            if CLASS_RE.search(desc) or hits:
                classes.append({
                    "dex": dex_name, "class": desc,
                    "superclass": cls.get("superclass"),
                    "source_file": cls.get("source_file"),
                    "matched_methods": hits[:100],
                    "method_count": len(methods),
                })
        for edge in item.get("profile_avatar_edges", []):
            edges.append({"dex": dex_name, **edge})
    # Explicitly separate direct class candidates from invoke-edge evidence.
    edges.sort(key=lambda e: (
        0 if re.search(r"MyProfileAvatarAssem|ProfileAvatarAssem|AvatarDelegate|AvatarComponentView", e.get("caller_class", "") + e.get("callee_owner", ""), re.I) else 1,
        e.get("caller_class", ""), e.get("caller_method", ""), e.get("callee_owner", ""), e.get("callee_method", "")
    ))
    resources = data.get("archive", {}).get("resource_table", {}).get("entries", [])
    resource_hits = [
        {"id": x.get("id"), "name": f'{x.get("package","")}:{x.get("type","")}/{x.get("name","")}', "value": x.get("value")}
        for x in resources
        if TEXT_RE.search(" ".join(str(x.get(k, "")) for k in ("package", "type", "name", "value")))
    ]
    strings = data.get("archive", {}).get("resource_string_samples", [])
    string_hits = [s for s in strings if TEXT_RE.search(str(s))][:3000]
    markers = data.get("dex_marker_index", {})
    dex_string_hits = sorted({
        str(s) for group in markers.values() for s in group
        if TEXT_RE.search(str(s))
    })[:5000]
    summary = {
        "schema": "ultramod-profile-avatar-audit-v1",
        "input": data.get("input", {}),
        "dex_files": len(dex),
        "defined_class_candidates": len(classes),
        "profile_avatar_invoke_edges": len(edges),
        "resource_name_candidates": len(resource_hits),
        "resource_string_candidates": len(string_hits),
        "dex_marker_string_candidates": len(dex_string_hits),
        "limits": [
            "Class candidates are selected from the Inspector's defined-class inventory; matching names do not prove feature ownership.",
            "profile_avatar_edges are decoded invoke instructions filtered by caller/callee owner or method names. They are static references, not runtime execution.",
            "Each DEX contributes at most 12,000 matching invoke edges; per-DEX truncation is possible and is reported as a cap, not as exhaustive absence.",
            "Resource and string matches are lexical leads. Server-side AB/config availability and runtime gating cannot be inferred from names alone."
        ],
        "classes": classes,
        "invoke_edges": edges,
        "resource_candidates": resource_hits,
        "resource_string_candidates": string_hits,
        "dex_string_candidates": dex_string_hits,
    }
    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "profile-avatar-audit.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    lines = [
        "# TikTok profile/avatar static cross-reference",
        "",
        f"APK: {summary['input'].get('file', '?')}",
        f"SHA-256: {summary['input'].get('sha256', '?')}",
        f"DEX files: {len(dex)}",
        f"Defined class candidates: {len(classes)}",
        f"Matched invoke edges: {len(edges)}",
        f"Resource-name candidates: {len(resource_hits)}",
        f"Resource-string candidates: {len(string_hits)}",
        "",
        "## Interpretation limits",
        *[f"- {x}" for x in summary["limits"]],
        "",
        "## Profile/avatar class candidates",
    ]
    for x in classes:
        lines.append(f"- [{x['dex']}] {x['class']} (super={x.get('superclass')}, methods={x['method_count']})")
        if x["matched_methods"]:
            lines.append("  - method-name hits: " + ", ".join(x["matched_methods"]))
    lines += ["", "## Filtered invoke edges (caller -> callee)"]
    for x in edges:
        lines.append(f"- [{x['dex']}] {x.get('caller_class')}.{x.get('caller_method')} -> {x.get('callee_owner')}.{x.get('callee_method')} @ dex+0x{x.get('dex_byte_offset', 0):x}")
    lines += ["", "## Resource-name candidates"]
    for x in resource_hits:
        lines.append(f"- {x['id']} {x['name']}" + (f" = {x['value']}" if x.get("value") is not None else ""))
    lines += ["", "## Resource string candidates"]
    lines += [f"- {x}" for x in string_hits]
    lines += ["", "## DEX marker-string candidates"]
    lines += [f"- {x}" for x in dex_string_hits]
    (args.out / "profile-avatar-audit.md").write_text("\n".join(lines), encoding="utf-8")
    print(f"DEX files: {len(dex)}")
    print(f"Class candidates: {len(classes)}")
    print(f"Filtered invoke edges: {len(edges)}")
    print(f"Resource-name candidates: {len(resource_hits)}")
    print(f"Report: {args.out.resolve()}")

if __name__ == "__main__":
    main()
