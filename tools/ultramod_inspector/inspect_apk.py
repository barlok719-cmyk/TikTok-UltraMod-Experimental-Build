#!/usr/bin/env python3
"""Read-only APK inventory; standard library only."""
import argparse, hashlib, json, re, struct, zipfile
from collections import Counter
from pathlib import Path

PATTERNS = {
 "comments": r"comment|feed_comment|video_comment|rightarea",
 "live": r"\blive\b|is_live|live_room|liveroom",
 "branding": r"logo|splash|launch|launcher|app_icon|ic_launcher",
 "feed": r"feed|aweme|recommend|for_you",
 "ads": r"\bad[s]?\b|advert|promotion|sponsor",
 "interaction": r"like|favorite|collect|share|follow|interact",
 "navigation": r"activity|fragment|assem|router|navigation",
 "network": r"retrofit|okhttp|cronet|graphql|endpoint|https?://",
 "settings": r"setting|preference|config|feature.?flag",
}
def sha(path):
 h=hashlib.sha256()
 with open(path,"rb") as f:
  for b in iter(lambda:f.read(1048576),b""): h.update(b)
 return h.hexdigest()
def uleb(data,p):
 v=s=0
 while p<len(data) and s<=28:
  b=data[p]; p+=1; v|=(b&127)<<s
  if not b&128:return v,p
  s+=7
 raise ValueError("bad ULEB128")
def dex_strings(data):
 if len(data)<112 or data[:4]!=b"dex\n": return []
 n,o=struct.unpack_from("<II",data,56)
 if n>2000000 or o+n*4>len(data): return []
 out=[]
 for i in range(n):
  off=struct.unpack_from("<I",data,o+i*4)[0]
  try:
   _,p=uleb(data,off); end=data.find(b"\0",p,min(len(data),p+16384))
   if end>=0: out.append(data[p:end].decode("utf-8","replace"))
  except (ValueError,struct.error): pass
 return out
def dex_class_matches(data, cap=300, target_only=False):
 """Map matching DEX class descriptors to their declared method names."""
 if len(data)<112 or data[:4]!=b"dex\n": return []
 try:
  string_size,string_off=struct.unpack_from("<II",data,56)
  type_size,type_off=struct.unpack_from("<II",data,64)
  method_size,method_off=struct.unpack_from("<II",data,88)
  class_size,class_off=struct.unpack_from("<II",data,96)
  if any(n>2000000 for n in (string_size,type_size,method_size,class_size)): return []
  if string_off+string_size*4>len(data) or type_off+type_size*4>len(data): return []
  if method_off+method_size*8>len(data) or class_off+class_size*32>len(data): return []
  strings=dex_strings(data)
  type_desc=[]
  for i in range(type_size):
   si=struct.unpack_from("<I",data,type_off+i*4)[0]
   type_desc.append(strings[si] if si<len(strings) else "")
  method_names=[]
  for i in range(method_size):
   _,_,name_idx=struct.unpack_from("<HHI",data,method_off+i*8)
   method_names.append(strings[name_idx] if name_idx<len(strings) else "")
  out=[]
  for i in range(class_size):
   off=class_off+i*32
   class_idx=struct.unpack_from("<I",data,off)[0]
   class_data_off=struct.unpack_from("<I",data,off+24)[0]
   desc=type_desc[class_idx] if class_idx<len(type_desc) else ""
   names=[]
   if class_data_off and class_data_off<len(data):
    p=class_data_off
    sf,p=uleb(data,p); inf,p=uleb(data,p); dm,p=uleb(data,p); vm,p=uleb(data,p)
    for count in (sf,inf):
     for _ in range(min(count,200000)):
      _,p=uleb(data,p); _,p=uleb(data,p)
    for count in (dm,vm):
     method_idx=0
     for _ in range(min(count,200000)):
      diff,p=uleb(data,p); _,p=uleb(data,p); _,p=uleb(data,p)
      method_idx+=diff
      if method_idx<len(method_names): names.append(method_names[method_idx])
   haystack=desc+" "+" ".join(names)
   groups=[k for k,pat in PATTERNS.items() if re.search(pat,haystack,re.I)]
   target=bool(re.search(r"RightAreaContainerAssem|FeedActionVisibility|LiveFilter|UltraModSettingsFragment|Splash|Launcher|Logo|Icon|Comment.*Assem|Feed.*Assem",desc,re.I))
   if (target if target_only else bool(groups)):
    out.append({"class":desc,"groups":groups,"methods":sorted(set(names))[:80]})
    if len(out)>=cap: break
  return out
 except (ValueError,struct.error,IndexError):
  return []
def dex_method_refs(data, cap=500):
 """List method-ID references owned by selected target classes."""
 if len(data)<112 or data[:4]!=b"dex\n": return []
 try:
  type_size,type_off=struct.unpack_from("<II",data,64)
  method_size,method_off=struct.unpack_from("<II",data,88)
  if type_size>2000000 or method_size>2000000: return []
  if type_off+type_size*4>len(data) or method_off+method_size*8>len(data): return []
  strings=dex_strings(data)
  types=[]
  for i in range(type_size):
   si=struct.unpack_from("<I",data,type_off+i*4)[0]
   types.append(strings[si] if si<len(strings) else "")
  out=[]
  for i in range(method_size):
   class_idx,proto_idx,name_idx=struct.unpack_from("<HHI",data,method_off+i*8)
   owner=types[class_idx] if class_idx<len(types) else ""
   if re.search(r"FeedActionVisibility|RightAreaContainerAssem|feedfilter/LiveFilter|UltraModSettingsFragment",owner,re.I):
    name=strings[name_idx] if name_idx<len(strings) else ""
    out.append({"owner":owner,"method":name,"method_id":i})
    if len(out)>=cap: break
  return out
 except (ValueError,struct.error,IndexError):
  return []
def printable(data):
 return (m.group().decode("latin-1") for m in re.finditer(rb"[\x20-\x7e]{5,}",data))
def classify(strings,cap):
 out={}
 for k,p in PATTERNS.items():
  vals=sorted({s[:500] for s in strings if re.search(p,s,re.I)})
  if vals: out[k]=vals[:cap]
 return out
def main():
 ap=argparse.ArgumentParser()
 ap.add_argument("apk",type=Path); ap.add_argument("--out",type=Path,default=Path("inspector-report"))
 a=ap.parse_args()
 if not a.apk.is_file(): ap.error("APK file not found")
 report={"schema":"ultramod-inspector-static-v1","input":{"file":a.apk.name,"size":a.apk.stat().st_size,"sha256":sha(a.apk)},
 "limitations":["Static data cannot prove runtime visibility or execution.","Binary XML/resource tables are inventoried, not fully decoded.","DEX string matches are leads, not call-graph evidence.","No credentials, cookies, tokens, messages or request bodies are collected."]}
 with zipfile.ZipFile(a.apk) as z:
  names=z.namelist(); dex=[]; allstr=[]; rstr=set()
  for name in sorted(x for x in names if re.fullmatch(r"classes\d*\.dex",x)):
   raw=z.read(name); ss=dex_strings(raw); allstr+=ss
   dex.append({"name":name,"size":len(raw),"sha256":hashlib.sha256(raw).hexdigest(),"dex_version":raw[4:7].decode("ascii","replace"),"strings_extracted":len(ss),"markers":classify(ss,100),"class_matches":dex_class_matches(raw),"target_classes":dex_class_matches(raw,1000,True),"target_method_refs":dex_method_refs(raw)})
  for name in names:
   if name=="resources.arsc" or (name.startswith("res/") and name.endswith(".xml")):
    try:
     for value in printable(z.read(name)):
      rstr.add(value[:500])
      if len(rstr)>=100000: break
    except Exception:pass
   if len(rstr)>=100000: break
  manifest=None
  if "AndroidManifest.xml" in names:
   raw=z.read("AndroidManifest.xml"); manifest={"size":len(raw),"format":"binary-or-text"}
   if raw.lstrip().startswith(b"<"):
    import xml.etree.ElementTree as ET
    try:
     root=ET.fromstring(raw); manifest.update({"format":"text-xml","package":root.attrib.get("package")})
    except Exception as e:manifest["parse_error"]=str(e)
  report.update({"archive":{"entries":len(names),"top_level_counts":dict(Counter(x.split("/",1)[0] if "/" in x else x for x in names)),"manifest":manifest,
   "dex":dex,"resource_paths":[x for x in names if x.startswith("res/") or x=="resources.arsc"][:20000],
   "native_libraries":[x for x in names if x.startswith("lib/") and x.endswith(".so")],"assets":[x for x in names if x.startswith("assets/")][:5000]},
   "dex_marker_index":classify(allstr,500),"resource_marker_index":classify(sorted(rstr),300),"resource_string_samples":sorted(rstr)[:1000]})
 a.out.mkdir(parents=True,exist_ok=True)
 (a.out/"report.json").write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding="utf-8")
 lines=["# UltraMod Inspector — static APK report","",f"APK: {a.apk.name}",f"SHA-256: {report['input']['sha256']}",f"ZIP entries: {len(names)}",f"DEX files: {len(dex)}","","## Limitations",*[f"- {x}" for x in report["limitations"]],"","## DEX markers"]
 for k,vals in report["dex_marker_index"].items():lines += [f"### {k}",*[f"- {v}" for v in vals[:80]],""]
 lines += ["## DEX class and method matches"]
 for item in dex:
  if item["class_matches"]:
   lines += [f"### {item['name']}",*[f"- {x['class']} [{', '.join(x['groups'])}]: {', '.join(x['methods'][:30])}" for x in item["class_matches"][:100]],""]
 lines += ["## Target DEX classes"]
 for item in dex:
  if item["target_classes"]:
   lines += [f"### {item['name']}",*[f"- {x['class']}: {', '.join(x['methods'][:50])}" for x in item["target_classes"]],""]
 lines += ["## Target DEX method references"]
 for item in dex:
  if item["target_method_refs"]:
   lines += [f"### {item['name']}",*[f"- {x['owner']} -> {x['method']} (method_id={x['method_id']})" for x in item["target_method_refs"]],""]
 lines += ["## Resource markers"]
 for k,vals in report["resource_marker_index"].items():lines += [f"### {k}",*[f"- {v}" for v in vals[:80]],""]
 (a.out/"report.md").write_text("\n".join(lines),encoding="utf-8")
 print("Report:",a.out.resolve()); print("APK SHA-256:",report["input"]["sha256"]); print("DEX files:",len(dex))
 print("Static inventory only; runtime behavior is not verified.")
if __name__=="__main__":main()
