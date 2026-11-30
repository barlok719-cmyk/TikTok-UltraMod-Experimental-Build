#!/usr/bin/env python3
"""Fast queries against the persistent ICQ SQLite index; does not rescan APK."""
import argparse,re,sqlite3
from pathlib import Path

def main():
 p=argparse.ArgumentParser()
 p.add_argument("--db",required=True); p.add_argument("--smali-root",required=True)
 p.add_argument("--terms",required=True); p.add_argument("--output",required=True)
 p.add_argument("--limit",type=int,default=80)
 a=p.parse_args(); con=sqlite3.connect(a.db); root=Path(a.smali_root)
 sha=con.execute("SELECT value FROM meta WHERE key='apk_sha256'").fetchone()[0]
 out=["# Indexed ICQ/TikTok targeted search\n","- APK SHA-256: %s\n"%sha,
      "- Search mode: SQLite only; no full-tree scan\n"]
 for term in [x.strip() for x in re.split(r"[;\\r\\n]+",a.terms) if x.strip()]:
  out.append("\n## Query: %s\n"%term)
  rows=con.execute("""SELECT DISTINCT c.id,c.descriptor,c.path FROM classes c
    LEFT JOIN strings s ON s.class_id=c.id WHERE c.descriptor LIKE ? OR s.value LIKE ?
    ORDER BY c.descriptor LIMIT ?""",("%"+term+"%","%"+term+"%",a.limit)).fetchall()
  out.append("### Classes and constants (%d max)\n"%len(rows))
  for cid,desc,path in rows:
   out.append("- %s — %s\n"%(desc,path))
   source=root/path
   constants=con.execute("SELECT line_no,value FROM strings WHERE class_id=? AND value LIKE ? ORDER BY line_no LIMIT 12",
      (cid,"%"+term+"%")).fetchall()
   for n,value in constants: out.append("  - string L%d: %s\n"%(n,value[:240]))
   calls=con.execute("""SELECT m.id,m.signature,m.start_line,m.end_line,i.callee,i.line_no FROM invokes i
      LEFT JOIN methods m ON m.id=i.caller_method_id WHERE i.caller_class_id=?
      AND (i.callee LIKE ? OR ? LIKE '%' || i.callee || '%') ORDER BY i.line_no LIMIT 20""",
      (cid,"%"+term+"%",term)).fetchall()
   if source.exists():
    src=source.read_text(encoding="utf-8",errors="replace").splitlines()
    for method_id,method,start,end,callee,n in calls:
     out.append("  - call L%d %s -> %s\n"%(n,method or "",callee))
     if start and end:
      lo=max(start-1,n-5); hi=min(end,n+7,len(src))
      for line_no in range(lo,hi):
       out.append("      %d: %s\n"%(line_no+1,src[line_no]))
   # Include relevant method snippets from the cached decoded source.
   sm=con.execute("SELECT signature,start_line,end_line FROM methods WHERE class_id=? AND signature LIKE ? LIMIT 6",
      (cid,"%"+term+"%")).fetchall()
   if not sm:
    sm=con.execute("""SELECT DISTINCT m.signature,m.start_line,m.end_line FROM methods m
       JOIN strings s ON s.method_id=m.id WHERE m.class_id=? AND s.value LIKE ? LIMIT 6""",
       (cid,"%"+term+"%")).fetchall()
   source=root/path
   if source.exists() and sm:
    src=source.read_text(encoding="utf-8",errors="replace").splitlines()
    for sig,start,end in sm:
     out.append("  - method %s (lines %d-%d)\n"%(sig,start,end))
     for line in src[max(0,start-1):min(len(src),end)][:100]:
      out.append("    "+line+"\n")
  # Incoming callers from the full call index.
  incoming=con.execute("""SELECT DISTINCT c.descriptor,m.signature,i.callee,i.line_no
    FROM invokes i JOIN classes c ON c.id=i.caller_class_id
    LEFT JOIN methods m ON m.id=i.caller_method_id
    WHERE i.callee LIKE ? ORDER BY c.descriptor LIMIT ?""",("%"+term+"%",a.limit)).fetchall()
  out.append("### Incoming invoke references (%d max)\n"%len(incoming))
  for owner,method,callee,n in incoming:
   out.append("- %s | %s -> %s (L%d)\n"%(owner,method or "",callee,n))
  refs=con.execute("""SELECT c.descriptor,r.ref_type,r.target,r.line_no FROM refs r
    JOIN classes c ON c.id=r.class_id WHERE r.target LIKE ? ORDER BY c.descriptor LIMIT ?""",
    ("%"+term+"%",a.limit)).fetchall()
  out.append("### Type/field references (%d max)\n"%len(refs))
  for owner,kind,target,n in refs: out.append("- %s | %s %s (L%d)\n"%(owner,kind,target,n))
 con.close(); dest=Path(a.output); dest.parent.mkdir(parents=True,exist_ok=True)
 dest.write_text("".join(out),encoding="utf-8")
 print("Wrote %s (%d bytes)"%(dest,dest.stat().st_size))
if __name__=="__main__": main()
