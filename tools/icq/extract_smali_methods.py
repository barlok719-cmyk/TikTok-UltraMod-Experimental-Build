#!/usr/bin/env python3
"""Extract complete smali method bodies for exact class descriptors and method names."""
import argparse
import sqlite3
from pathlib import Path

def parse_targets(path):
    targets=[]
    for raw in Path(path).read_text(encoding="utf-8").splitlines():
        line=raw.strip()
        if not line or line.startswith("#"):
            continue
        if "|" not in line:
            raise SystemExit(f"Invalid target line: {raw}")
        descriptor,names=line.split("|",1)
        targets.append((descriptor.strip(),{x.strip() for x in names.split(",") if x.strip()}))
    return targets

def extract_methods(source, names):
    lines=source.read_text(encoding="utf-8",errors="replace").splitlines()
    result=[]
    i=0
    while i<len(lines):
        if lines[i].startswith(".method "):
            start=i
            header=lines[i]
            name=header.rsplit(" ",1)[-1].split("(",1)[0]
            j=i+1
            while j<len(lines) and lines[j].strip()!=".end method":
                j+=1
            if j<len(lines):
                if '*' in names or name in names:
                    result.append((header,start+1,j+1,"\n".join(lines[start:j+1])))
                i=j
        i+=1
    return result

def main():
    p=argparse.ArgumentParser()
    p.add_argument("--db",required=True)
    p.add_argument("--smali-root",required=True)
    p.add_argument("--targets",required=True)
    p.add_argument("--output",required=True)
    a=p.parse_args()
    con=sqlite3.connect(a.db)
    root=Path(a.smali_root)
    out=["# Exact smali method extraction\n","\nGenerated from cached decoded DEX and unified SQLite index.\n"]
    for descriptor,names in parse_targets(a.targets):
        rows=con.execute("SELECT path FROM classes WHERE descriptor=?",(descriptor,)).fetchall()
        out.append(f"\n## Class {descriptor}\n")
        if not rows:
            out.append("NOT FOUND: exact descriptor absent from index.\n")
            continue
        for (relpath,) in rows:
            source=root/relpath
            out.append(f"\n### Source: {relpath}\n")
            if not source.is_file():
                out.append("SOURCE FILE MISSING from restored DEX cache.\n")
                continue
            methods=extract_methods(source,names)
            if not methods:
                out.append("No methods matched the requested exact names.\n")
                continue
            for header,start,end,body in methods:
                out.append(f"\n#### {header} (source lines {start}-{end})\n")
                out.append("```smali\n"+body+"\n```\n")
    con.close()
    dest=Path(a.output)
    dest.parent.mkdir(parents=True,exist_ok=True)
    dest.write_text("".join(out),encoding="utf-8")
    print(f"Wrote {dest} ({dest.stat().st_size} bytes)")
if __name__=="__main__": main()
