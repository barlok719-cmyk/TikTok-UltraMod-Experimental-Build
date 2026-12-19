#!/usr/bin/env python3
"""Build/search a reusable offline research index for an Android APK.

Requires: Python 3.10+, JADX, apktool. Optional: aapt2.
No APK or decompiled output is committed to Git.
"""
from __future__ import annotations
import argparse, csv, hashlib, json, os, re, shutil, sqlite3, subprocess, sys, time, zipfile, tempfile
from pathlib import Path
from xml.etree import ElementTree as ET

TEXT_EXT = {".java",".kt",".smali",".xml",".json",".txt",".properties",".html",".htm",".js",".css",".proto",".yaml",".yml",".csv",".md",".gradle",".toml"}
SKIP_DIRS = {".git","build",".gradle","node_modules"}
MAX_TEXT_BYTES = 20 * 1024 * 1024

def run(cmd, log, allow_nonzero=False):
    log.parent.mkdir(parents=True, exist_ok=True)
    with log.open("w", encoding="utf-8") as f:
        p = subprocess.run(cmd, stdout=f, stderr=subprocess.STDOUT, text=True)
    if p.returncode and not allow_nonzero:
        raise RuntimeError(f"Command failed ({p.returncode}): {' '.join(map(str,cmd))}; see {log}")
    return p.returncode

def sha256(path):
    h=hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda:f.read(1024*1024),b""): h.update(chunk)
    return h.hexdigest()

def walk_files(root):
    for base, dirs, files in os.walk(root):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for name in files:
            p=Path(base)/name
            if p.is_file(): yield p

def zip_inventory(apk, out):
    rows=[]
    with zipfile.ZipFile(apk) as z:
        for i in z.infolist():
            rows.append((i.filename, i.file_size, i.compress_size, hex(i.CRC), i.compress_type, i.is_dir()))
    with (out/"apk_entries.csv").open("w",newline="",encoding="utf-8") as f:
        w=csv.writer(f); w.writerow(["path","size","compressed_size","crc32","compression","is_dir"]); w.writerows(rows)
    dex=[r[0] for r in rows if re.fullmatch(r"classes(\d*)\.dex",Path(r[0]).name)]
    libs=[r[0] for r in rows if "/lib/" in r[0] and r[0].endswith(".so")]
    (out/"dex_inventory.txt").write_text("\n".join(sorted(dex))+"\n",encoding="utf-8")
    (out/"native_libraries.txt").write_text("\n".join(sorted(libs))+"\n",encoding="utf-8")
    return len(rows),dex,libs

def resource_inventory(decoded, out):
    rows=[]
    res=decoded/"res"
    if res.exists():
        for p in walk_files(res):
            rows.append((p.relative_to(decoded).as_posix(),p.suffix,p.stat().st_size))
    with (out/"resource_inventory.csv").open("w",newline="",encoding="utf-8") as f:
        w=csv.writer(f); w.writerow(["path","extension","size"]); w.writerows(sorted(rows))
    # Extract named resources and string values from values XML.
    values=[]
    for p in (res/"values").glob("*.xml") if (res/"values").exists() else []:
        try:
            root=ET.parse(p).getroot()
            for node in root:
                name=node.attrib.get("name","")
                if name:
                    value="".join(node.itertext()).strip()
                    values.append((p.name,node.tag,name,value[:4000]))
        except Exception as e:
            values.append((p.name,"PARSE_ERROR","",str(e)))
    with (out/"values_catalog.csv").open("w",newline="",encoding="utf-8") as f:
        w=csv.writer(f); w.writerow(["source_file","resource_type","name","value"]); w.writerows(values)
    return len(rows),len(values)

def manifest_inventory(decoded, out):
    path=decoded/"AndroidManifest.xml"
    rows=[]
    permissions=[]
    package=""
    app_meta={}
    if path.exists():
        root=ET.parse(path).getroot()
        package=root.attrib.get("package","")
        ns="{http://schemas.android.com/apk/res/android}"
        for node in root:
            if node.tag.endswith("uses-permission") or node.tag.endswith("uses-permission-sdk-23"):
                permissions.append((node.attrib.get(ns+"name",""),node.attrib.get(ns+"maxSdkVersion","")))
        app=root.find("application")
        if app is not None:
            for key in ("label","icon","roundIcon","theme","allowBackup","debuggable","usesCleartextTraffic","networkSecurityConfig"):
                if ns+key in app.attrib: app_meta[key]=app.attrib[ns+key]
            kinds={"activity","activity-alias","service","receiver","provider"}
            for node in app:
                tag=node.tag.split("}")[-1]
                if tag not in kinds: continue
                name=node.attrib.get(ns+"name","")
                exported=node.attrib.get(ns+"exported","")
                enabled=node.attrib.get(ns+"enabled","")
                permission=node.attrib.get(ns+"permission","")
                filters=[]
                for filt in node.findall("intent-filter"):
                    actions=[x.attrib.get(ns+"name","") for x in filt.findall("action")]
                    cats=[x.attrib.get(ns+"name","") for x in filt.findall("category")]
                    filters.append("actions="+",".join(actions)+";categories="+",".join(cats))
                rows.append((tag,name,exported,enabled,permission," | ".join(filters)))
    with (out/"manifest_components.csv").open("w",newline="",encoding="utf-8") as f:
        w=csv.writer(f); w.writerow(["component_type","name","exported","enabled","permission","intent_filters"]); w.writerows(rows)
    with (out/"manifest_permissions.csv").open("w",newline="",encoding="utf-8") as f:
        w=csv.writer(f); w.writerow(["permission","max_sdk"]); w.writerows(permissions)
    (out/"manifest_summary.json").write_text(json.dumps({"package":package,"application":app_meta,"components":len(rows),"permissions":len(permissions)},ensure_ascii=False,indent=2),encoding="utf-8")
    return len(rows),len(permissions),package

def build_index(source_roots, db_path, inventory_path):
    db_path.parent.mkdir(parents=True,exist_ok=True)
    if db_path.exists(): db_path.unlink()
    con=sqlite3.connect(db_path)
    con.execute("PRAGMA journal_mode=WAL")
    con.execute("""CREATE TABLE files(id INTEGER PRIMARY KEY,path TEXT UNIQUE,root TEXT,ext TEXT,size INTEGER,sha256 TEXT,kind TEXT)""")
    con.execute("""CREATE VIRTUAL TABLE content USING fts5(path UNINDEXED, kind UNINDEXED, body, tokenize='unicode61')""")
    inv=[]
    count=0
    for root in source_roots:
        if not root.exists(): continue
        for p in walk_files(root):
            rel=p.relative_to(root).as_posix()
            size=p.stat().st_size
            ext=p.suffix.lower()
            kind="source" if ext in {".java",".kt",".smali"} else "resource" if ext==".xml" else "text"
            digest=""
            try:
                digest=sha256(p)
            except Exception: pass
            inv.append((str(p),str(root),ext,size,digest,kind))
            if ext in TEXT_EXT and size<=MAX_TEXT_BYTES:
                try:
                    body=p.read_text(encoding="utf-8",errors="replace")
                    con.execute("INSERT INTO content(path,kind,body) VALUES(?,?,?)",(str(p),kind,body))
                except Exception: pass
            count+=1
            if count%1000==0: con.commit()
    con.executemany("INSERT INTO files(path,root,ext,size,sha256,kind) VALUES(?,?,?,?,?,?)",inv)
    con.commit()
    with inventory_path.open("w",newline="",encoding="utf-8") as f:
        w=csv.writer(f); w.writerow(["path","root","extension","size","sha256","kind"]); w.writerows(inv)
    con.close()
    return count

def run_jadx_per_dex(apk, jadx_dir, out):
    """Decompile each DEX independently to cap peak heap use on hosted runners."""
    results=[]
    jadx_dir.mkdir(parents=True,exist_ok=True)
    with zipfile.ZipFile(apk) as z, tempfile.TemporaryDirectory(prefix="ultramod-dex-") as tmp:
        dex_names=[n for n in z.namelist() if re.fullmatch(r"classes(\d*)\.dex",Path(n).name)]
        dex_names.sort(key=lambda n: 1 if Path(n).name=="classes.dex" else int(re.search(r"(\d+)",Path(n).name).group(1)))
        for index,name in enumerate(dex_names,1):
            dex_path=Path(tmp)/Path(name).name
            with z.open(name) as src, dex_path.open("wb") as dst:
                shutil.copyfileobj(src,dst)
            dex_out=jadx_dir/Path(name).stem
            log=out/f"logs_jadx_{Path(name).stem}.txt"
            env=os.environ.copy()
            env["JAVA_TOOL_OPTIONS"]="-Xmx5g -XX:+UseG1GC"
            cmd=["jadx","--deobf","--show-bad-code","--no-res","--threads-count","2","-d",str(dex_out),str(dex_path)]
            with log.open("w",encoding="utf-8") as f:
                proc=subprocess.run(cmd,stdout=f,stderr=subprocess.STDOUT,text=True,env=env)
            source_count=sum(1 for p in walk_files(dex_out) if p.suffix.lower() in {".java",".kt"}) if dex_out.exists() else 0
            results.append({"dex":Path(name).name,"exit_code":proc.returncode,"source_files":source_count,"log":log.name})
            print(f"JADX {index}/{len(dex_names)}: {name} exit={proc.returncode}, sources={source_count}",flush=True)
    (out/"jadx_dex_results.json").write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding="utf-8")
    total_sources=sum(x["source_files"] for x in results)
    failed=[x for x in results if x["exit_code"]!=0 or x["source_files"]==0]
    return total_sources,failed,results


def build(args):
    apk=Path(args.apk).resolve()
    if not apk.is_file(): raise SystemExit(f"APK not found: {apk}")
    out=Path(args.out).resolve()
    out.mkdir(parents=True,exist_ok=True)
    actual=sha256(apk)
    if args.expected_sha256 and actual.lower()!=args.expected_sha256.lower():
        raise SystemExit(f"SHA-256 mismatch. expected={args.expected_sha256} actual={actual}")
    for tool in ("jadx","apktool"):
        if not shutil.which(tool): raise SystemExit(f"Required tool not found in PATH: {tool}")
    started=time.time()
    raw=out/"raw"
    decoded=out/"apktool"
    jadx=out/"jadx"
    raw.mkdir(exist_ok=True)
    entries,dex,libs=zip_inventory(apk,out)
    run(["apktool","d","-f",str(apk),"-o",str(decoded)],out/"logs_apktool.txt")
    jadx_sources,jadx_failed_dex,jadx_results=run_jadx_per_dex(apk,jadx,out)
    if jadx_sources == 0:
        raise RuntimeError("JADX produced no Java/Kotlin source files across all DEX files; inspect per-DEX logs")
    rc,vc=resource_inventory(decoded,out)
    components,permissions,package=manifest_inventory(decoded,out)
    roots=[jadx,decoded]
    files=build_index(roots,out/"search.sqlite3",out/"file_inventory.csv")
    manifest=decoded/"AndroidManifest.xml"
    summary={
      "apk":apk.name,"sha256":actual,"size_bytes":apk.stat().st_size,
      "expected_sha256_verified":bool(args.expected_sha256),
      "apk_archive_entries":entries,"dex_files":dex,"native_libraries":libs,
      "jadx_source_files":jadx_sources,"jadx_dex_results":jadx_results,
      "jadx_failed_dex_count":len(jadx_failed_dex),"jadx_partial_decompilation":len(jadx_failed_dex)>0,
      "decoded_resource_files":rc,"values_xml_entries":vc,"manifest_components":components,"manifest_permissions":permissions,"package":package,"indexed_files":files,
      "search_database":"search.sqlite3","file_inventory":"file_inventory.csv",
      "resource_inventory":"resource_inventory.csv","values_catalog":"values_catalog.csv",
      "manifest_path":str(manifest) if manifest.exists() else None,
      "elapsed_seconds":round(time.time()-started,1),
      "tools":{"jadx":subprocess.run(["jadx","--version"],capture_output=True,text=True).stdout.strip(),
               "apktool":subprocess.run(["apktool","--version"],capture_output=True,text=True).stdout.strip()}
    }
    (out/"analysis_summary.json").write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding="utf-8")
    (out/"README_INDEX.txt").write_text(
      "APK research index\n\n"
      "Search: python analyze_apk.py search --db search.sqlite3 --query 'LiveAweme OR isLive'\n"
      "Inspect JADX output under jadx/ and decoded resources/Smali under apktool/.\n"
      "See analysis_summary.json, apk_entries.csv, resource_inventory.csv and values_catalog.csv.\n",
      encoding="utf-8")
    print(json.dumps(summary,ensure_ascii=False,indent=2))

def search(args):
    db=Path(args.db)
    if not db.exists(): raise SystemExit(f"Database not found: {db}")
    con=sqlite3.connect(db)
    try:
        rows=con.execute("SELECT path,kind,snippet(content,2,'[',']',' … ',18) FROM content WHERE content MATCH ? LIMIT ?",(args.query,args.limit)).fetchall()
    except sqlite3.OperationalError as e:
        raise SystemExit(f"FTS query error: {e}. Use quoted terms or AND/OR, e.g. 'LiveAweme OR isLive'.")
    for path,kind,snippet in rows:
        print(f"\n[{kind}] {path}\n  {snippet}")
    print(f"\nResults: {len(rows)}")
    con.close()

def main():
    p=argparse.ArgumentParser(description="Full APK decode + offline full-text research index")
    sub=p.add_subparsers(dest="cmd",required=True)
    b=sub.add_parser("build")
    b.add_argument("--apk",required=True); b.add_argument("--out",default="apk-research-48.2.3")
    b.add_argument("--expected-sha256",default="")
    b.set_defaults(func=build)
    s=sub.add_parser("search")
    s.add_argument("--db",default="apk-research-48.2.3/search.sqlite3")
    s.add_argument("--query",required=True); s.add_argument("--limit",type=int,default=50)
    s.set_defaults(func=search)
    a=p.parse_args(); a.func(a)

if __name__=="__main__": main()
