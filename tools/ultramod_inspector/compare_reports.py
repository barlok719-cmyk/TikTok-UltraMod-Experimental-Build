#!/usr/bin/env python3
"""Compare two UltraMod Inspector static APK reports."""
import argparse, json
from pathlib import Path

def load(path):
    data=json.loads(Path(path).read_text(encoding="utf-8"))
    if not str(data.get("schema","")).startswith("ultramod-inspector-static-"):
        raise ValueError(f"Unsupported report schema: {data.get('schema')}")
    return data

def resources(report):
    return {x["id"]: {k:x.get(k) for k in ("package","type","name","value","value_type","config","kind")}
            for x in report.get("archive",{}).get("resource_table",{}).get("entries",[])}

def classes(report):
    out={}
    for dex in report.get("archive",{}).get("dex",[]):
        for cls in dex.get("class_inventory",[]):
            out[cls.get("descriptor","")]=sorted(m.get("name","") for m in cls.get("methods",[]))
        # Older reports still have marker-matched classes.
        for cls in dex.get("target_classes",[]):
            out.setdefault(cls.get("class",""),sorted(cls.get("methods",[])))
    return out

def call_edges(report):
    edges=set()
    for dex in report.get("archive",{}).get("dex",[]):
        for e in dex.get("invoke_edges",[])+dex.get("invoke_callsites",[]):
            edges.add((e.get("caller_class","")+"."+e.get("caller_method",""),
                       e.get("callee_owner","")+"."+e.get("callee_method","")))
    return edges

def resource_refs(report):
    out=set()
    for dex in report.get("archive",{}).get("dex",[]):
        for ref in dex.get("resource_id_refs",[]):
            out.add((ref.get("class","")+"."+ref.get("method",""),ref.get("resource_id",""),ref.get("resource_name","")))
    return out

def xml_files(report):
    out={}
    for x in report.get("archive",{}).get("xml_index",[]):
        signature=[]
        for e in x.get("elements",[]):
            signature.append((e.get("tag",""),tuple(sorted((a.get("name",""),str(a.get("value",""))) for a in e.get("attributes",[])))))
        out[x.get("path","")]=signature
    return out

def diff_map(a,b):
    ak,bk=set(a),set(b)
    changed=[k for k in sorted(ak&bk) if a[k]!=b[k]]
    return {"added":sorted(bk-ak),"removed":sorted(ak-bk),"changed":changed}

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("old",type=Path); ap.add_argument("new",type=Path)
    ap.add_argument("--out",type=Path,default=Path("inspector-diff"))
    args=ap.parse_args()
    old,new=load(args.old),load(args.new)
    sections={
      "resources":diff_map(resources(old),resources(new)),
      "classes_and_methods":diff_map(classes(old),classes(new)),
      "xml_files":diff_map(xml_files(old),xml_files(new)),
      "dex_resource_id_refs":{"added":sorted(resource_refs(new)-resource_refs(old)),
                              "removed":sorted(resource_refs(old)-resource_refs(new))},
      "invoke_edges":{"added":sorted(call_edges(new)-call_edges(old)),
                      "removed":sorted(call_edges(old)-call_edges(new))}}
    result={"schema":"ultramod-inspector-diff-v1",
      "old":{"file":old.get("input",{}).get("file"),"sha256":old.get("input",{}).get("sha256")},
      "new":{"file":new.get("input",{}).get("file"),"sha256":new.get("input",{}).get("sha256")},
      "sections":sections}
    args.out.mkdir(parents=True,exist_ok=True)
    (args.out/"diff.json").write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding="utf-8")
    lines=["# UltraMod Inspector — version comparison","",
      f"Old: {result['old']['file']} ({result['old']['sha256']})",
      f"New: {result['new']['file']} ({result['new']['sha256']})",""]
    for name,section in sections.items():
      lines += [f"## {name}"]
      for key,value in section.items():
        lines.append(f"- {key}: {len(value)}")
        for sample in value[:30]: lines.append(f"  - {sample}")
      lines.append("")
    (args.out/"diff.md").write_text("\n".join(lines),encoding="utf-8")
    print(f"Version diff written to {args.out}")
    for name,section in sections.items():
      print(name, {k:len(v) for k,v in section.items()})

if __name__=="__main__":
    main()
