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

def dex_class_inventory(data, class_cap=25000, method_cap=250000):
 """Index every defined DEX class and its declared direct/virtual methods."""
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
  types=[]
  for i in range(type_size):
   si=struct.unpack_from("<I",data,type_off+i*4)[0]
   types.append(strings[si] if si<len(strings) else "")
  method_ids=[]
  for i in range(method_size):
   ci,pi,ni=struct.unpack_from("<HHI",data,method_off+i*8)
   method_ids.append({"owner":types[ci] if ci<len(types) else "",
                      "name":strings[ni] if ni<len(strings) else ""})
  out=[]; total_methods=0
  for ci in range(min(class_size,class_cap)):
   off=class_off+ci*32
   class_idx,access_flags,super_idx=struct.unpack_from("<III",data,off)
   source_idx=struct.unpack_from("<I",data,off+16)[0]
   class_data_off=struct.unpack_from("<I",data,off+24)[0]
   desc=types[class_idx] if class_idx<len(types) else ""
   item={"descriptor":desc,"access_flags":access_flags,
         "superclass":types[super_idx] if super_idx<len(types) else None,
         "source_file":strings[source_idx] if source_idx<len(strings) else None,
         "methods":[]}
   if class_data_off and class_data_off<len(data):
    p=class_data_off
    sf,p=uleb(data,p); inf,p=uleb(data,p); dm,p=uleb(data,p); vm,p=uleb(data,p)
    for count in (sf,inf):
     for _ in range(min(count,200000)):
      _,p=uleb(data,p); _,p=uleb(data,p)
    for count in (dm,vm):
     method_idx=0
     for _ in range(min(count,200000)):
      diff,p=uleb(data,p); flags,p=uleb(data,p); code_off,p=uleb(data,p)
      method_idx+=diff
      mid=method_ids[method_idx] if method_idx<len(method_ids) else {"name":"?","owner":desc}
      item["methods"].append({"method_id":method_idx,"name":mid["name"],
                              "access_flags":flags,"code_off":code_off})
      total_methods+=1
      if total_methods>=method_cap: break
     if total_methods>=method_cap: break
   out.append(item)
   if total_methods>=method_cap: break
  return out
 except (ValueError,struct.error,IndexError,OverflowError):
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

def dex_invoke_callsites(data, cap=2000, target_only=True, caller_pattern=None, callee_pattern=None):
 """Decode invoke instructions; optional regex filters retain cross-DEX profile/avatar leads."""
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
  types=[]
  for i in range(type_size):
   si=struct.unpack_from("<I",data,type_off+i*4)[0]
   types.append(strings[si] if si<len(strings) else "")
  methods=[]
  for i in range(method_size):
   ci,pi,ni=struct.unpack_from("<HHI",data,method_off+i*8)
   methods.append({"owner":types[ci] if ci<len(types) else "",
                   "name":strings[ni] if ni<len(strings) else "", "method_id":i})
  # DEX instruction widths in 16-bit code units. Unknown/reserved opcodes stop
  # decoding that method rather than risking false callsite offsets.
  widths=[1]*256
  for op in (0x02,0x05,0x08,0x13,0x15,0x16,0x19,0x1a,0x1c,0x1f,0x20,0x23,
             0x29,0x2d,0x2e,0x2f,0x30,0x31,0x32,0x33,0x34,0x35,0x36,0x37,
             0x22,0x24,0x25,*range(0x38,0x3e),*range(0x44,0x70),*range(0x74,0x79),*range(0x90,0xb0),*range(0xd0,0xe3),0xfe,0xff):
   widths[op]=2
  for op in (0x03,0x06,0x09,0x14,0x17,0x1b,0x24,0x25,0x26,0x2a,0x2b,0x2c,
             0x6e,0x6f,0x70,0x71,0x72,0x74,0x75,0x76,0x77,0x78):
   widths[op]=3
  for op in (*range(0x3e,0x44),0x73,0x79,0x7a,*range(0xe3,0xfa)):
   widths[op]=0
  widths[0x18]=5
  widths[0xfa]=4; widths[0xfb]=4; widths[0xfc]=3; widths[0xfd]=3
  out=[]
  def payload_width(units,pos):
   ident=units[pos] & 0xffff
   if ident==0x0100 and pos+2<len(units):
    return 4 + ((units[pos+1]&0xffff)*2)
   if ident==0x0200 and pos+2<len(units):
    return 2 + ((units[pos+1]&0xffff)*4)
   if ident==0x0300 and pos+4<len(units):
    elem=units[pos+1]&0xffff
    count=(units[pos+2]&0xffff)|((units[pos+3]&0xffff)<<16)
    return 4 + (elem*count+1)//2
   return 0
  for ci in range(class_size):
   co=class_off+ci*32
   class_idx=struct.unpack_from("<I",data,co)[0]
   class_data_off=struct.unpack_from("<I",data,co+24)[0]
   caller=types[class_idx] if class_idx<len(types) else ""
   if target_only and not re.search(r"RightAreaContainerAssem|FeedActionVisibility|Comment.*Assem|Feed.*Assem",caller,re.I):
    continue
   if not class_data_off or class_data_off>=len(data): continue
   p=class_data_off
   sf,p=uleb(data,p); inf,p=uleb(data,p); dm,p=uleb(data,p); vm,p=uleb(data,p)
   for count in (sf,inf):
    for _ in range(min(count,200000)):
     _,p=uleb(data,p); _,p=uleb(data,p)
   for count in (dm,vm):
    method_idx=0
    for _ in range(min(count,200000)):
     diff,p=uleb(data,p); _,p=uleb(data,p); code_off,p=uleb(data,p)
     method_idx+=diff
     if not code_off or code_off+16>len(data): continue
     mi=methods[method_idx] if method_idx<len(methods) else None
     if mi is None: continue
     insns_size=struct.unpack_from("<I",data,code_off+12)[0]
     start=code_off+16; end=start+insns_size*2
     if end>len(data): continue
     units=list(struct.unpack_from("<"+"H"*insns_size,data,start)) if insns_size else []
     pos=0
     while pos<len(units):
      first=units[pos]; op=first&0xff
      if op==0 and first>>8:
       w=payload_width(units,pos)
       if not w or pos+w>len(units): break
       pos+=w; continue
      if op in (0x6e,0x6f,0x70,0x71,0x72,0x74,0x75,0x76,0x77,0x78,0xfa,0xfb):
       if pos+1>=len(units): break
       target_idx=units[pos+1]
       target=methods[target_idx] if target_idx<len(methods) else None
       if target and (not target_only or re.search(r"FeedActionVisibility|RightAreaContainerAssem|LiveFilter|UltraModSettingsFragment",target["owner"],re.I)) and (not caller_pattern and not callee_pattern or (caller_pattern and re.search(caller_pattern,caller,re.I)) or (callee_pattern and re.search(callee_pattern,target["owner"]+"."+target["name"],re.I))):
        out.append({"caller_class":caller,"caller_method":mi["name"],
                    "callee_owner":target["owner"],"callee_method":target["name"],
                    "method_id":target_idx,"opcode":"0x%02x"%op,
                    "code_unit_offset":pos,"dex_byte_offset":start+pos*2})
        if len(out)>=cap: return out
      w=widths[op]
      if w<1 or pos+w>len(units): break
      pos+=w
  return out
 except (ValueError,struct.error,IndexError,OverflowError):
  return []



def dex_resource_id_refs(data, resource_names, cap=10000):
 """Find DEX const instructions whose literal values match known Android resource IDs."""
 if len(data)<112 or data[:4]!=b"dex\n" or not resource_names: return []
 try:
  type_size,type_off=struct.unpack_from("<II",data,64)
  method_size,method_off=struct.unpack_from("<II",data,88)
  class_size,class_off=struct.unpack_from("<II",data,96)
  if any(n>2000000 for n in (type_size,method_size,class_size)): return []
  if type_off+type_size*4>len(data) or method_off+method_size*8>len(data) or class_off+class_size*32>len(data): return []
  strings=dex_strings(data)
  types=[]
  for i in range(type_size):
   si=struct.unpack_from("<I",data,type_off+i*4)[0]
   types.append(strings[si] if si<len(strings) else "")
  methods=[]
  for i in range(method_size):
   ci,pi,ni=struct.unpack_from("<HHI",data,method_off+i*8)
   methods.append({"owner":types[ci] if ci<len(types) else "",
                   "name":strings[ni] if ni<len(strings) else ""})
  widths=[1]*256
  for op in (0x02,0x05,0x08,0x13,0x15,0x16,0x19,0x1a,0x1c,0x1f,0x20,0x23,
             0x29,0x2d,0x2e,0x2f,0x30,0x31,0x32,0x33,0x34,0x35,0x36,0x37,
             0x22,0x24,0x25,*range(0x38,0x3e),*range(0x44,0x70),*range(0x74,0x79),*range(0x90,0xb0),*range(0xd0,0xe3),0xfe,0xff):
   widths[op]=2
  for op in (0x03,0x06,0x09,0x14,0x17,0x1b,0x24,0x25,0x26,0x2a,0x2b,0x2c,
             0x6e,0x6f,0x70,0x71,0x72,0x74,0x75,0x76,0x77,0x78):
   widths[op]=3
  for op in (*range(0x3e,0x44),0x73,0x79,0x7a,*range(0xe3,0xfa)):
   widths[op]=0
  widths[0x18]=5; widths[0xfa]=4; widths[0xfb]=4; widths[0xfc]=3; widths[0xfd]=3
  out=[]
  def payload_width(units,pos):
   ident=units[pos]&0xffff
   if ident==0x0100 and pos+2<len(units): return 4+((units[pos+1]&0xffff)*2)
   if ident==0x0200 and pos+2<len(units): return 2+((units[pos+1]&0xffff)*4)
   if ident==0x0300 and pos+4<len(units):
    elem=units[pos+1]&0xffff
    count=(units[pos+2]&0xffff)|((units[pos+3]&0xffff)<<16)
    return 4+(elem*count+1)//2
   return 0
  for ci in range(class_size):
   co=class_off+ci*32
   class_idx=struct.unpack_from("<I",data,co)[0]
   class_data_off=struct.unpack_from("<I",data,co+24)[0]
   owner=types[class_idx] if class_idx<len(types) else ""
   if not class_data_off or class_data_off>=len(data): continue
   p=class_data_off
   sf,p=uleb(data,p); inf,p=uleb(data,p); dm,p=uleb(data,p); vm,p=uleb(data,p)
   for count in (sf,inf):
    for _ in range(min(count,200000)):
     _,p=uleb(data,p); _,p=uleb(data,p)
   for count in (dm,vm):
    method_idx=0
    for _ in range(min(count,200000)):
     diff,p=uleb(data,p); _,p=uleb(data,p); code_off,p=uleb(data,p)
     method_idx+=diff
     if not code_off or code_off+16>len(data): continue
     mi=methods[method_idx] if method_idx<len(methods) else {"name":"?"}
     insns_size=struct.unpack_from("<I",data,code_off+12)[0]
     start=code_off+16; end=start+insns_size*2
     if end>len(data): continue
     units=list(struct.unpack_from("<"+"H"*insns_size,data,start)) if insns_size else []
     pos=0
     while pos<len(units):
      first=units[pos]; op=first&0xff
      if op==0 and first>>8:
       w=payload_width(units,pos)
       if not w or pos+w>len(units): break
       pos+=w; continue
      value=None
      if op==0x12:
       value=(first>>12)&0xf
       if value&8: value-=16
      elif op==0x13 and pos+1<len(units):
       value=struct.unpack("<h",struct.pack("<H",units[pos+1]))[0]
      elif op==0x14 and pos+2<len(units):
       value=(units[pos+1]&0xffff)|((units[pos+2]&0xffff)<<16)
      elif op==0x15 and pos+1<len(units):
       value=(units[pos+1]&0xffff)<<16
      if value is not None:
       rid="0x%08x"%(value&0xffffffff)
       if rid in resource_names:
        out.append({"class":owner,"method":mi["name"],"resource_id":rid,
                    "resource_name":resource_names[rid],"code_unit_offset":pos,
                    "dex_byte_offset":start+pos*2})
        if len(out)>=cap: return out
      w=widths[op]
      if w<1 or pos+w>len(units): break
      pos+=w
  return out
 except (ValueError,struct.error,IndexError,OverflowError):
  return []

def arsc_string_pool(data, base, chunk_end):
 """Decode one Android ResStringPool chunk; return strings and next chunk offset."""
 if base+28>chunk_end: raise ValueError("short string pool")
 typ,hs,sz=struct.unpack_from("<HHI",data,base)
 if typ!=0x0001 or hs<28 or base+sz>chunk_end: raise ValueError("invalid string pool")
 count,style_count,flags,strings_start,styles_start=struct.unpack_from("<IIIII",data,base+8)
 if count>1000000 or base+hs+count*4>base+sz: raise ValueError("string pool bounds")
 offsets=[struct.unpack_from("<I",data,base+hs+i*4)[0] for i in range(count)]
 utf8=bool(flags&0x100)
 out=[]
 def u8len(buf,p):
  a=buf[p]; p+=1
  if a&0x80: a=((a&0x7f)<<8)|buf[p]; p+=1
  return a,p
 def u16len(buf,p):
  a=struct.unpack_from("<H",buf,p)[0]; p+=2
  if a&0x8000: a=((a&0x7fff)<<16)|struct.unpack_from("<H",buf,p)[0]; p+=2
  return a,p
 for off in offsets:
  p=base+strings_start+off
  if p>=base+sz: out.append(""); continue
  try:
   if utf8:
    _,p=u8len(data,p); n,p=u8len(data,p)
    end=data.index(0,p,min(base+sz,p+n+1))
    out.append(data[p:end].decode("utf-8","replace"))
   else:
    n,p=u16len(data,p); end=p+n*2
    if end>base+sz: out.append(""); continue
    out.append(data[p:end].decode("utf-16le","replace"))
  except (ValueError,IndexError,struct.error):
   out.append("")
 return out,base+sz

def parse_resources_arsc(data, entry_cap=250000):
 """Decode package/type/key names and resource IDs from resources.arsc."""
 result={"format":"android-resources-table","packages":[],"entries":[],"errors":[]}
 if len(data)<12: return result
 try:
  root_type,root_hs,root_size=struct.unpack_from("<HHI",data,0)
  if root_type!=0x0002 or root_hs<12 or root_size>len(data): 
   result["errors"].append("invalid table header"); return result
  package_count=struct.unpack_from("<I",data,8)[0]
  pos=root_hs
  global_strings=[]
  while pos+8<=root_size:
   typ,hs,sz=struct.unpack_from("<HHI",data,pos)
   if sz<8 or pos+sz>root_size: raise ValueError("invalid top-level chunk")
   if typ==0x0001:
    global_strings,_=arsc_string_pool(data,pos,pos+sz)
   elif typ==0x0200:
    if hs<284: raise ValueError("short package header")
    package_id=struct.unpack_from("<I",data,pos+8)[0]
    name_raw=data[pos+12:pos+12+256]
    package_name=name_raw.decode("utf-16le","ignore").split("\0",1)[0]
    type_strings_off=struct.unpack_from("<I",data,pos+268)[0]
    key_strings_off=struct.unpack_from("<I",data,pos+276)[0]
    type_id_offset=struct.unpack_from("<I",data,pos+284)[0] if hs>=288 else 0
    def pool_at(rel):
     if not rel: return []
     p=pos+rel
     if p+8>pos+sz: return []
     t,ph,ps=struct.unpack_from("<HHI",data,p)
     if t!=0x0001 or ps<ph or p+ps>pos+sz: return []
     vals,_=arsc_string_pool(data,p,pos+sz)
     return vals
    type_names=pool_at(type_strings_off); key_names=pool_at(key_strings_off)
    pkg={"id":package_id,"name":package_name,"type_count":len(type_names),"key_count":len(key_names)}
    result["packages"].append(pkg)
    cp=pos+hs
    while cp+8<=pos+sz:
     ct,ch,cs=struct.unpack_from("<HHI",data,cp)
     if cs<8 or cp+cs>pos+sz: break
     if ct==0x0201 and ch>=20:
      type_id=data[cp+8]; flags=data[cp+9]
      entry_count,entries_start=struct.unpack_from("<II",data,cp+12)
      type_name=type_names[type_id-1] if type_id and type_id<=len(type_names) else "type_%d"%type_id
      config_size=struct.unpack_from("<I",data,cp+20)[0] if ch>=24 and cp+24<=cp+cs else 0
      config_hex=data[cp+20:cp+min(ch,20+min(config_size,64))].hex() if config_size else ""
      offset_width=2 if flags&0x02 else 4
      offset_bytes=entry_count*offset_width
      if entry_count>1000000 or ch+offset_bytes>cs:
       result["errors"].append("invalid entry offsets in "+type_name)
      else:
       for slot in range(entry_count):
        if flags&0x01:
         packed=struct.unpack_from("<HH",data,cp+ch+slot*4)
         idx,eo=packed[0],packed[1]*4
        else:
         idx=slot
         raw_off=struct.unpack_from("<H" if offset_width==2 else "<I",data,cp+ch+slot*offset_width)[0]
         eo=0xffffffff if (raw_off==0xffff if offset_width==2 else raw_off==0xffffffff) else raw_off*(4 if offset_width==2 else 1)
        if eo==0xffffffff: continue
        ep=cp+entries_start+eo
        if ep+8>cp+cs: continue
        esize,eflags,key_idx=struct.unpack_from("<HHI",data,ep)
        if esize<8 or ep+esize>cp+cs: continue
        key=key_names[key_idx] if key_idx<len(key_names) else "key_%d"%key_idx
        rid=(package_id<<24)|((type_id+type_id_offset)<<16)|idx
        entry={"id":"0x%08x"%rid,"package":package_name,"type":type_name,"name":key,"config":config_hex}
        if eflags&1:
         entry["kind"]="complex"
        elif ep+esize+8<=cp+cs:
         value_size,value_res0,value_type=struct.unpack_from("<HBB",data,ep+esize)
         value_data=struct.unpack_from("<I",data,ep+esize+4)[0]
         entry["value_type"]=value_type
         if value_type==0x03 and value_data<len(global_strings):
          entry["value"]=global_strings[value_data]
         elif value_type==0x01: entry["value"]="@0x%08x"%value_data
         elif value_type==0x12: entry["value"]=bool(value_data)
         else: entry["value"]="0x%08x"%value_data
        result["entries"].append(entry)
        if len(result["entries"])>=entry_cap:
         result["truncated"]=True
         result["entry_count"]=len(result["entries"])
         return result
     cp+=cs
   pos+=sz
  result["package_count_declared"]=package_count
  result["entry_count"]=len(result["entries"])
 except (ValueError,IndexError,struct.error,UnicodeError) as e:
  result["errors"].append(str(e))
  result["entry_count"]=len(result["entries"])
 return result


def parse_binary_xml(data, resource_names=None, element_cap=20000):
 """Decode Android binary XML into bounded element/attribute metadata."""
 result={"format":"binary-xml","elements":[],"errors":[]}
 if len(data)<8: return result
 try:
  root_type,root_hs,root_size=struct.unpack_from("<HHI",data,0)
  if root_type!=0x0003 or root_hs<8 or root_size>len(data):
   result["errors"].append("invalid binary XML header"); return result
  strings=[]; resource_ids=[]; pos=root_hs; stack=[]
  def string_at(i):
   return strings[i] if 0<=i<len(strings) else ""
  def typed_value(vtype,value):
   if vtype==0x03: return string_at(value)
   if vtype==0x01: return "@0x%08x"%value
   if vtype==0x02: return "?0x%08x"%value
   if vtype==0x12: return bool(value)
   if vtype==0x10: return value if value<0x80000000 else value-0x100000000
   if vtype==0x11: return "0x%08x"%value
   if vtype==0x04:
    return struct.unpack("<f",struct.pack("<I",value))[0]
   return {"type":"0x%02x"%vtype,"data":"0x%08x"%value}
  while pos+8<=root_size:
   typ,hs,sz=struct.unpack_from("<HHI",data,pos)
   if sz<8 or pos+sz>root_size: raise ValueError("invalid XML chunk")
   if typ==0x0001:
    strings,_=arsc_string_pool(data,pos,pos+sz)
   elif typ==0x0180:
    count=(sz-hs)//4
    resource_ids=list(struct.unpack_from("<"+"I"*count,data,pos+hs)) if count else []
   elif typ==0x0102 and hs>=16 and pos+hs+20<=pos+sz:
    ns_idx,name_idx,attr_start,attr_size,attr_count=struct.unpack_from("<IIHHH",data,pos+16)
    if attr_size<20: raise ValueError("invalid XML attribute size")
    attrs_pos=pos+16+attr_start
    attrs=[]
    for i in range(min(attr_count,1000)):
     ap=attrs_pos+i*attr_size
     if ap+20>pos+sz: break
     ans,aname,raw=struct.unpack_from("<III",data,ap)
     vsize,vres,vtype=struct.unpack_from("<HBB",data,ap+12)
     vdata=struct.unpack_from("<I",data,ap+16)[0]
     attr_name=string_at(aname)
     attr={"name":attr_name,"namespace":string_at(ans) if ans!=0xffffffff else None}
     if aname<len(resource_ids): attr["resource_id"]="0x%08x"%resource_ids[aname]
     if not attr_name and attr.get("resource_id"):
      attr["name"]=(resource_names or {}).get(attr["resource_id"],"android:attr/"+attr["resource_id"])
     attr["value"]=string_at(raw) if raw!=0xffffffff else typed_value(vtype,vdata)
     if resource_names and attr.get("resource_id") in resource_names:
      attr["resource_name"]=resource_names[attr["resource_id"]]
     attrs.append(attr)
    element_index=len(result["elements"])
    result["elements"].append({"tag":string_at(name_idx),"namespace":string_at(ns_idx) if ns_idx!=0xffffffff else None,"parent":stack[-1] if stack else None,"depth":len(stack),"attributes":attrs})
    stack.append(element_index)
    if len(result["elements"])>=element_cap:
     result["truncated"]=True; break
   elif typ==0x0103:
    if stack: stack.pop()
   pos+=sz
  result["element_count"]=len(result["elements"])
 except (ValueError,IndexError,struct.error,OverflowError) as e:
  result["errors"].append(str(e))
  result["element_count"]=len(result["elements"])
 return result

def parse_text_xml(data, element_cap=20000):
 """Normalize textual XML to the same bounded element index."""
 import xml.etree.ElementTree as ET
 result={"format":"text-xml","elements":[],"errors":[]}
 try:
  root=ET.fromstring(data)
  def walk(node,parent=None,depth=0):
   if len(result["elements"])>=element_cap:
    result["truncated"]=True; return
   tag=node.tag.rsplit("}",1)[-1]
   attrs={k.rsplit("}",1)[-1]:v for k,v in node.attrib.items()}
   idx=len(result["elements"])
   result["elements"].append({"tag":tag,"parent":parent,"depth":depth,"attributes":[{"name":k,"value":v} for k,v in attrs.items()]})
   for child in list(node): walk(child,idx,depth+1)
  walk(root)
  result["root_tag"]=root.tag.rsplit("}",1)[-1]
  result["element_count"]=len(result["elements"])
 except Exception as e:
  result["errors"].append(str(e)); result["element_count"]=len(result["elements"])
 return result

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
 report={"schema":"ultramod-inspector-static-v6","input":{"file":a.apk.name,"size":a.apk.stat().st_size,"sha256":sha(a.apk)},
 "limitations":["Static data cannot prove runtime visibility or execution.","resources.arsc and Android binary/text XML are indexed with bounded element/attribute metadata; complex resource bags are not fully resolved.","DEX class/method definitions, bounded invoke edges and resource-ID constants are static indexes; unsupported opcodes or per-DEX caps can leave gaps.","Invoke callsites are decoded static instructions, not proof of runtime execution.","No credentials, cookies, tokens, messages or request bodies are collected."]}
 with zipfile.ZipFile(a.apk) as z:
  names=z.namelist(); dex=[]; allstr=[]; rstr=set()
  resource_table={"format":"missing","packages":[],"entries":[],"errors":[]}
  if "resources.arsc" in names:
   try: resource_table=parse_resources_arsc(z.read("resources.arsc"))
   except Exception as e: resource_table={"format":"android-resources-table","packages":[],"entries":[],"errors":[str(e)]}
  resource_names={e["id"]:e["package"]+":"+e["type"]+"/"+e["name"] for e in resource_table.get("entries",[])}
  for name in sorted(x for x in names if re.fullmatch(r"classes\d*\.dex",x)):
   raw=z.read(name); ss=dex_strings(raw); allstr+=ss
   dex.append({"name":name,"size":len(raw),"sha256":hashlib.sha256(raw).hexdigest(),"dex_version":raw[4:7].decode("ascii","replace"),"strings_extracted":len(ss),"markers":classify(ss,100),"class_matches":dex_class_matches(raw,5000),"target_classes":dex_class_matches(raw,5000,True),"class_inventory":dex_class_inventory(raw),"target_method_refs":dex_method_refs(raw,2000),"invoke_callsites":dex_invoke_callsites(raw),"invoke_edges":dex_invoke_callsites(raw,1000,False),"profile_avatar_edges":dex_invoke_callsites(raw,12000,False, r"Avatar|Profile|Header|Navbar|NavBar|Drag|Touch|Gesture|Alignment|Position", r"Avatar|Profile|Header|Navbar|NavBar|Drag|Touch|Gesture|Alignment|Position|LongClick"),"resource_id_refs":dex_resource_id_refs(raw,resource_names)})
  for name in names:
   if name=="resources.arsc" or (name.startswith("res/") and name.endswith(".xml")):
    try:
     for value in printable(z.read(name)):
      rstr.add(value[:500])
      if len(rstr)>=100000: break
    except Exception:pass
   if len(rstr)>=100000: break
  manifest=None; xml_index=[]
  if "AndroidManifest.xml" in names:
   raw=z.read("AndroidManifest.xml")
   manifest=parse_text_xml(raw) if raw.lstrip().startswith(b"<") else parse_binary_xml(raw,resource_names)
   manifest["size"]=len(raw)
   for e in manifest.get("elements",[]):
    if e.get("tag")=="manifest":
     for attr in e.get("attributes",[]):
      if attr.get("name")=="package": manifest["package"]=attr.get("value")
  xml_candidates=sorted(x for x in names if x.startswith("res/") and x.endswith(".xml"))
  xml_index_truncated=len(xml_candidates)>25000
  for xml_name in xml_candidates[:25000]:
   try:
    raw=z.read(xml_name)
    parsed=parse_text_xml(raw) if raw.lstrip().startswith(b"<") else parse_binary_xml(raw,resource_names)
    if parsed.get("element_count") or parsed.get("errors"):
     xml_index.append({"path":xml_name,**parsed})
   except Exception as e: xml_index.append({"path":xml_name,"format":"unknown","errors":[str(e)]})
  report.update({"archive":{"entries":len(names),"top_level_counts":dict(Counter(x.split("/",1)[0] if "/" in x else x for x in names)),"manifest":manifest,"xml_index":xml_index,"xml_index_truncated":xml_index_truncated,"xml_file_count":len(xml_candidates),
   "dex":dex,"resource_table":resource_table,"resource_names":resource_names,"resource_paths":[x for x in names if x.startswith("res/") or x=="resources.arsc"][:50000],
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
 lines += ["## Full DEX class/method inventory",f"- Defined classes indexed: {sum(len(x.get('class_inventory',[])) for x in dex)}",f"- Declared methods indexed: {sum(sum(len(c.get('methods',[])) for c in x.get('class_inventory',[])) for x in dex)}"]
 for item in dex:
  if item.get("class_inventory"):
   lines += [f"### {item['name']}",*[f"- {c['descriptor']} ({len(c['methods'])} methods): {', '.join(m['name'] for m in c['methods'][:30])}" for c in item["class_inventory"][:200]],""]
 lines += ["## Decoded invoke instruction callsites"]
 for item in dex:
  if item["invoke_callsites"]:
   lines += [f"### {item['name']}",*[f"- {x['caller_class']}.{x['caller_method']} @ code_unit={x['code_unit_offset']} (dex_byte={x['dex_byte_offset']}) -> {x['callee_owner']}.{x['callee_method']} [{x['opcode']}, method_id={x['method_id']}]" for x in item["invoke_callsites"]], ""]
 lines += ["## Bounded full invoke graph",f"- Invoke edges indexed: {sum(len(x.get('invoke_edges',[])) for x in dex)}"]
 for item in dex:
  if item.get("invoke_edges"):
   lines += [f"### {item['name']}",*[f"- {x['caller_class']}.{x['caller_method']} -> {x['callee_owner']}.{x['callee_method']} @ {x['dex_byte_offset']}" for x in item["invoke_edges"][:300]],""]
 lines += ["## DEX resource-ID references",f"- Resource-ID references found: {sum(len(x.get('resource_id_refs',[])) for x in dex)}"]
 for item in dex:
  if item.get("resource_id_refs"):
   lines += [f"### {item['name']}",*[f"- {x['class']}.{x['method']} -> {x['resource_id']} {x['resource_name']} @ {x['dex_byte_offset']}" for x in item["resource_id_refs"][:300]],""]
 lines += ["## Decoded Android resource table",f"- Packages: {len(report['archive']['resource_table'].get('packages',[]))}",f"- Entries: {report['archive']['resource_table'].get('entry_count',len(report['archive']['resource_table'].get('entries',[])))}"]
 for pkg in report["archive"]["resource_table"].get("packages",[]): lines.append(f"- Package {pkg['name']} (id={pkg['id']:#x}), types={pkg['type_count']}, keys={pkg['key_count']}")
 for entry in report["archive"]["resource_table"].get("entries",[])[:5000]: lines.append(f"- {entry['id']} {entry['package']}:{entry['type']}/{entry['name']}"+(f" = {entry['value']}" if "value" in entry else ""))
 for err in report["archive"]["resource_table"].get("errors",[]): lines.append(f"- Parser note: {err}")
 lines += ["## Android XML index",f"- XML files parsed: {len(report['archive'].get('xml_index',[]))}"]
 for x in report["archive"].get("xml_index",[])[:25000]:
  lines.append(f"- {x['path']}: {x.get('element_count',0)} elements ({x.get('format')})")
 lines += ["## Resource markers"]
 for k,vals in report["resource_marker_index"].items():lines += [f"### {k}",*[f"- {v}" for v in vals[:80]],""]
 (a.out/"report.md").write_text("\n".join(lines),encoding="utf-8")
 print("Report:",a.out.resolve()); print("APK SHA-256:",report["input"]["sha256"]); print("DEX files:",len(dex))
 print("Static inventory only; runtime behavior is not verified.")
if __name__=="__main__":main()
