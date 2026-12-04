#!/usr/bin/env python3
"""Read-only DEX inventory for TikTok overlay lifecycle and runtime color paths."""
from __future__ import annotations
import argparse, hashlib, re, shutil, tempfile
from pathlib import Path
from .apkzip import Apk
from .dex import _run_smali

DEX_NAME = re.compile(r"^classes(?:[2-9]|[1-9][0-9]+)?\.dex$")
COMPONENTS = [
"com.ss.android.ugc.feed.platform.componentmanager.view.InteractAreaRootLayout",
"com.ss.android.ugc.aweme.feed.assem.avatar.FeedAvatarAssemWrap",
"com.ss.android.ugc.aweme.feed.assem.digg.VideoDiggAssem",
"com.ss.android.ugc.aweme.feed.assem.videocomment.VideoCommentAssem",
"com.ss.android.ugc.aweme.feed.favorite.VideoFavoriteAssem",
"com.ss.android.ugc.aweme.feed.assem.share.VideoShareAssem",
"com.ss.android.ugc.aweme.feed.assem.music.VideoMusicCoverAssem",
"com.ss.android.ugc.aweme.feed.assem.videoauthorinfo.VideoAuthorInfoRelationAssem",
"com.ss.android.ugc.aweme.feed.assem.desc.VideoDescAssem",
"com.ss.android.ugc.aweme.feed.assem.music.VideoMusicTitleAssem",
"com.ss.android.ugc.aweme.feed.assem.videoauthorinfo.VideoInfoGenreTagContainerAssem",
"com.ss.android.ugc.aweme.feed.assem.tikbot.TakoAssem",
"com.ss.android.ugc.aweme.feed.assem.tikbot.TakoAssemRoof",
]
HUSH_MARKERS = ["VideoOverlayHider", "GlobalLayoutHook", "view_rootview", "long_press_layout"]
COLOR_METHODS = [
"getColor", "getColorStateList", "resolveAttribute", "setTextColor",
"setBackgroundColor", "setTint", "setTintList", "setColorFilter",
"getDrawable", "getDimension", "getTheme",
]
API_OWNERS = [
"Landroid/content/res/Resources;", "Landroid/content/Context;",
"Landroid/content/res/TypedArray;", "Landroid/graphics/drawable/Drawable;",
"Landroid/widget/TextView;", "Landroid/view/View;",
"Landroid/content/res/ColorStateList;", "Landroid/graphics/Paint;",
]
def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("apk", type=Path); p.add_argument("--smali-jar", type=Path, required=True)
    p.add_argument("--output", type=Path, required=True); p.add_argument("--api", type=int, default=35)
    p.add_argument("--expected-version", default="48.1.2")
    a=p.parse_args(); a.output.mkdir(parents=True, exist_ok=True)
    retained=a.output/"candidate-smali"; retained.mkdir(exist_ok=True)
    sha=hashlib.sha256()
    with a.apk.open("rb") as f:
        for chunk in iter(lambda:f.read(1024*1024), b""): sha.update(chunk)
    lines=["TikTok 48.1.2 overlay/theme DEX inventory (READ ONLY)",
           f"APK: {a.apk.name}", f"APK SHA256: {sha.hexdigest()}",
           "No DEX or APK entries are modified.", ""]
    apk=Apk(str(a.apk))
    try:
        names=sorted(n for n in apk.names() if DEX_NAME.fullmatch(n))
        lines.append(f"DEX files: {len(names)}")
        if not names: raise RuntimeError("No classes*.dex entries found")
        comp_bytes=[(n, ("L"+n.replace(".","/")+";").encode()) for n in COMPONENTS]
        raw_candidates=[]
        with tempfile.TemporaryDirectory(prefix="tt48-dex-inventory-") as tmp:
            root=Path(tmp)
            for i,dexname in enumerate(names,1):
                raw=apk.read(dexname)
                comp_hits=[n for n,b in comp_bytes if b in raw]
                hush_hits=[m for m in HUSH_MARKERS if m.encode() in raw]
                color_hits=[m for m in COLOR_METHODS if m.encode() in raw]
                if comp_hits or hush_hits or color_hits:
                    raw_candidates.append((i,dexname,raw,comp_hits,hush_hits,color_hits))
            lines.append(f"DEX files with target strings/API markers: {len(raw_candidates)}")
            component_seen=set(); color_classes=set(); method_rows=[]
            for i,dexname,raw,comp_hits,hush_hits,color_hits in raw_candidates:
                dexfile=root/dexname; dexfile.write_bytes(raw)
                out=root/f"smali-{i}"
                _run_smali(a.smali_jar,"com.android.tools.smali.baksmali.Main",
                    ["d","-a",str(a.api),"-j","4","-o",str(out),str(dexfile)])
                lines.append(f"\n[{dexname}] component strings={len(comp_hits)}; Hush markers={','.join(hush_hits) or '-'}; color/API method strings={','.join(color_hits) or '-'}")
                for sf in out.rglob("*.smali"):
                    src=sf.read_text(encoding="utf-8",errors="replace")
                    cm=re.search(r"^\.class\s+[^\n]*?\s(L[^;]+;)",src,re.M)
                    desc=cm.group(1) if cm else sf.stem
                    class_hits=[n for n in COMPONENTS if ("L"+n.replace(".","/")+";") in src]
                    relevant_color=[]
                    for method in COLOR_METHODS:
                        if method not in src: continue
                        if any(owner in src and method in src for owner in API_OWNERS) or method in ("setTextColor","setBackgroundColor","setTint","setTintList","setColorFilter"):
                            relevant_color.append(method)
                    if class_hits:
                        component_seen.update(class_hits)
                    if class_hits or relevant_color:
                        dest=retained/dexname/sf.relative_to(out)
                        dest.parent.mkdir(parents=True,exist_ok=True); shutil.copy2(sf,dest)
                    if class_hits:
                        lines.append("  COMPONENT CLASS "+desc+" :: "+", ".join(class_hits))
                        for match in re.finditer(r"(?m)^\.method[^\n]*|(?m)^\.end method",src):
                            pass
                        for m in re.finditer(r"(?ms)^\.method[^\n]*\n(.*?)^\.end method",src):
                            body=m.group(1)
                            if "onViewCreated" in m.group(0) or "Landroid/view/View;" in body:
                                sig=m.group(0).splitlines()[0].strip()
                                if "onViewCreated" in sig:
                                    lines.append("    lifecycle candidate: "+sig)
                    if relevant_color:
                        color_classes.add(desc)
                        for m in re.finditer(r"(?ms)^\.method[^\n]*\n(.*?)^\.end method",src):
                            body=m.group(1)
                            calls=sorted(set(re.findall(r"invoke-\w+\s+\{[^\n]*\},\s*(L[^;]+;)->([^ (]+)\(([^)]*)\)(\S+)",body)))
                            hits=[f"{o}->{name}({args}){ret}" for o,name,args,ret in calls
                                  if name in COLOR_METHODS]
                            if hits:
                                method_rows.append((desc,m.group(0).splitlines()[0].strip(),hits))
            lines += ["", "COMPONENT COVERAGE"]
            for n in COMPONENTS:
                lines.append(("FOUND " if n in component_seen else "NOT FOUND ") + n)
            lines += ["", f"Classes with color-related calls retained: {len(color_classes)}",
                      f"Methods with matching Android color calls: {len(method_rows)}"]
            for desc,sig,hits in method_rows:
                lines.append(f"  {desc} {sig}")
                for h in hits: lines.append("    "+h)
            lines += ["", "Interpretation limits:",
              "- A class string match is not proof the component is instantiated in the target feed.",
              "- Lifecycle compatibility requires a concrete onViewCreated(View) method in the exact component class or inherited owner.",
              "- Color call inventory is a callsite map, not proof every dynamic color path is covered.",
              "- candidate-smali contains complete classes with overlay component or color API evidence."]
        (a.output/"overlay-theme-dex-inventory.txt").write_text("\n".join(lines)+"\n",encoding="utf-8")
        print("\n".join(lines),flush=True)
    finally: apk.close()
if __name__=="__main__": main()
