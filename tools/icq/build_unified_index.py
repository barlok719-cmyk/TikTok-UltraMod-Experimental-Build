#!/usr/bin/env python3
"""Single-pass persistent SQLite index for decoded TikTok smali. Read-only."""
import argparse, hashlib, os, re, sqlite3, time
from pathlib import Path

CLASS=re.compile(r"^\.class\b.*?\s(L[^;]+;)")
METHOD=re.compile(r"^\.method\b")
INVOKE=re.compile(r"\binvoke-[^\s]+\s+\{[^}]*\},\s*(L[^;]+;->[^\s]+)")
CONST=re.compile(r'\bconst-string(?:/jumbo)?\s+[^,]+,\s*"((?:\\.|[^"\\])*)"')
FIELD=re.compile(r"\b(?:iget|iput|sget|sput)[^\s]*\s+[^,]+,\s*(L[^;]+;->[^\s]+)")
TYPE=re.compile(r"L[0-9A-Za-z_$/.-]+;")

SCHEMA="""
PRAGMA journal_mode=WAL;
PRAGMA synchronous=NORMAL;
CREATE TABLE meta(key TEXT PRIMARY KEY,value TEXT NOT NULL);
CREATE TABLE classes(id INTEGER PRIMARY KEY,descriptor TEXT UNIQUE,path TEXT,line_count INTEGER,byte_size INTEGER);
CREATE TABLE methods(id INTEGER PRIMARY KEY,class_id INTEGER,signature TEXT,start_line INTEGER,end_line INTEGER);
CREATE TABLE strings(id INTEGER PRIMARY KEY,class_id INTEGER,method_id INTEGER,line_no INTEGER,value TEXT,raw_line TEXT);
CREATE TABLE invokes(id INTEGER PRIMARY KEY,caller_class_id INTEGER,caller_method_id INTEGER,callee TEXT,line_no INTEGER);
CREATE TABLE refs(id INTEGER PRIMARY KEY,class_id INTEGER,method_id INTEGER,ref_type TEXT,target TEXT,line_no INTEGER);
CREATE TABLE scan_files(path TEXT PRIMARY KEY,byte_size INTEGER,sha1 TEXT);
CREATE INDEX idx_class_desc ON classes(descriptor);
CREATE INDEX idx_method_sig ON methods(signature);
CREATE INDEX idx_string_value ON strings(value);
CREATE INDEX idx_string_class ON strings(class_id);
CREATE INDEX idx_invoke_callee ON invokes(callee);
CREATE INDEX idx_invoke_caller ON invokes(caller_class_id);
CREATE INDEX idx_ref_target ON refs(target);
"""

TARGETS=[
"GifEmoji","GifEmojiResponse","GifEmojiListState","GifEmojiViewModel","StickerBean",
"SearchGifViewHolder","CommentStickerStruct","CommentInputContent","CommentPublishViewModel",
"CommentApiV2","ICommentApiV2","GifContent","FeatureAttachmentContent","Emoji",
"StickerItem","StickerBase","SetSticker","AiMojiStickerSet","StickerUrlStruct",
"IMStickerApi","IMStickerPanelEventViewModel","CommentStickerPanelAssem","PortraitInputKeyboard",
"KeyboardVMV2","DefaultStickerClickHandler","GiphyInfo","GifReceivePowerCell","GifCardReusedUISlot",
"CommentGifPublishRequestModel","image_extra","sticker_info","animatedUrl","sticker_id","setId",
"sourceStickerSetId","imageId","stcker_type","emoticon_data","sticker_list","next_cursor","has_more",
"unknown","unsupported","fallback","shortcode","emoticon","emoji","sticker",
"/aweme/v1/comment/publish/","/tiktok/v2/im/sticker/comment/save/"
]

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("--root",required=True); ap.add_argument("--db",required=True)
    ap.add_argument("--apk-sha",required=True); ap.add_argument("--report",required=True)
    a=ap.parse_args(); root=Path(a.root); db=Path(a.db); db.parent.mkdir(parents=True,exist_ok=True)
    if db.exists(): db.unlink()
    con=sqlite3.connect(db); con.executescript(SCHEMA)
    con.executemany("INSERT INTO meta VALUES(?,?)",[("apk_sha256",a.apk_sha),("schema_version","1")])
    totals=dict(files=0,classes=0,methods=0,strings=0,invokes=0,refs=0)
    started=time.time(); pending=0
    for base,dirs,names in os.walk(root):
        dirs.sort()
        for name in sorted(names):
            if not name.endswith(".smali"): continue
            p=Path(base)/name
            try: raw=p.read_bytes(); src=raw.decode("utf-8","replace")
            except OSError: continue
            lines=src.splitlines()
            decl=next((x for x in lines[:40] if CLASS.match(x)),None)
            if not decl: continue
            desc=CLASS.match(decl).group(1); rel=p.relative_to(root).as_posix()
            cid=con.execute("INSERT INTO classes(descriptor,path,line_count,byte_size) VALUES(?,?,?,?)",
                (desc,rel,len(lines),len(raw))).lastrowid
            con.execute("INSERT INTO scan_files VALUES(?,?,?)",(rel,len(raw),hashlib.sha1(raw).hexdigest()))
            totals["files"]+=1; totals["classes"]+=1
            mid=None
            for n,line in enumerate(lines,1):
                s=line.strip()
                if METHOD.match(s):
                    mid=con.execute("INSERT INTO methods(class_id,signature,start_line,end_line) VALUES(?,?,?,?)",
                        (cid,s,n,n)).lastrowid; totals["methods"]+=1
                elif s.startswith(".end method") and mid is not None:
                    con.execute("UPDATE methods SET end_line=? WHERE id=?",(n,mid)); mid=None
                m=CONST.search(line)
                if m:
                    value=m.group(1).replace(r'\"','"').replace(r'\\','\\')
                    con.execute("INSERT INTO strings(class_id,method_id,line_no,value,raw_line) VALUES(?,?,?,?,?)",
                        (cid,mid,n,value,s)); totals["strings"]+=1
                m=INVOKE.search(line)
                if m:
                    con.execute("INSERT INTO invokes(caller_class_id,caller_method_id,callee,line_no) VALUES(?,?,?,?)",
                        (cid,mid,m.group(1),n)); totals["invokes"]+=1
                m=FIELD.search(line)
                if m:
                    con.execute("INSERT INTO refs(class_id,method_id,ref_type,target,line_no) VALUES(?,?,?,?,?)",
                        (cid,mid,"field",m.group(1),n)); totals["refs"]+=1
                if any(x in line for x in ("check-cast","new-instance","instance-of","const-class")):
                    for target in set(TYPE.findall(line)):
                        con.execute("INSERT INTO refs(class_id,method_id,ref_type,target,line_no) VALUES(?,?,?,?,?)",
                            (cid,mid,"type",target,n)); totals["refs"]+=1
            pending+=1
            if pending>=1200:
                con.commit(); pending=0
                print("[index] files=%d methods=%d strings=%d"%(totals["files"],totals["methods"],totals["strings"]),flush=True)
    con.commit()
    stamp=time.strftime("%Y-%m-%dT%H:%M:%SZ",time.gmtime())
    con.execute("INSERT INTO meta VALUES('indexed_at_utc',?)",(stamp,)); con.commit()
    out=Path(a.report); out.parent.mkdir(parents=True,exist_ok=True)
    report=["# Unified ICQ / TikTok static research index\n",
      "- APK SHA-256: %s\n"%a.apk_sha,"- Indexed at: %s\n"%stamp,
      "- Method: one traversal of decoded smali; SQLite persistent index; read-only\n"]
    for table in ("classes","methods","strings","invokes","refs"):
        count=con.execute("SELECT COUNT(*) FROM "+table).fetchone()[0]
        report.append("- %s rows: %s\n"%(table,format(count,",")))
    report.append("\n## Target inventory\n")
    for term in TARGETS:
        nc=con.execute("SELECT COUNT(*) FROM classes WHERE descriptor LIKE ?",("%"+term+"%",)).fetchone()[0]
        ns=con.execute("SELECT COUNT(*) FROM strings WHERE value LIKE ?",("%"+term+"%",)).fetchone()[0]
        if nc or ns:
            report.append("\n### %s — classes %d; string constants %d\n"%(term,nc,ns))
            rows=con.execute("""SELECT DISTINCT c.descriptor,c.path FROM classes c LEFT JOIN strings s
              ON s.class_id=c.id WHERE c.descriptor LIKE ? OR s.value LIKE ? ORDER BY c.descriptor LIMIT 40""",
              ("%"+term+"%","%"+term+"%")).fetchall()
            for d,p in rows: report.append("- %s — %s\n"%(d,p))
    report.append("\n## Cross-reference candidates\n")
    for term in ("GifEmoji","StickerBean","GifEmojiResponse","SearchGifViewHolder","CommentStickerStruct",
      "CommentPublishViewModel","GifContent","FeatureAttachmentContent","SetSticker","StickerItem",
      "IMSticker","CommentApiV2","ICommentApiV2","Emoji"):
        rows=con.execute("""SELECT c.descriptor,m.signature,i.callee,i.line_no FROM invokes i
          JOIN classes c ON c.id=i.caller_class_id LEFT JOIN methods m ON m.id=i.caller_method_id
          WHERE i.callee LIKE ? OR c.descriptor LIKE ? ORDER BY c.descriptor,i.line_no LIMIT 100""",
          ("%"+term+"%","%"+term+"%")).fetchall()
        if rows:
            report.append("\n### %s (up to 100)\n"%term)
            for owner,method,callee,n in rows:
                report.append("- %s | %s -> %s (line %d)\n"%(owner,method or "",callee,n))
    report.append("\n## Marker / fallback candidates\n")
    for q in ("unknown","unsupported","fallback","shortcode","emoticon","emoji","sticker"):
        rows=con.execute("""SELECT c.descriptor,s.line_no,s.value FROM strings s JOIN classes c
          ON c.id=s.class_id WHERE lower(s.value) LIKE ? ORDER BY c.descriptor LIMIT 120""",
          ("%"+q+"%",)).fetchall()
        if rows:
            report.append("\n### %s (up to 120)\n"%q)
            for owner,n,value in rows: report.append("- %s:%d — %s\n"%(owner,n,value[:240]))
    out.write_text("".join(report),encoding="utf-8")
    print("[complete] "+", ".join("%s=%s"%(k,v) for k,v in totals.items())+
      "; elapsed=%.1fs; db=%d bytes"%(time.time()-started,db.stat().st_size),flush=True)
    print("[report] %s (%d bytes)"%(out,out.stat().st_size),flush=True)
    con.close()

if __name__=="__main__": main()
