import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("correlate_runtime.py")
spec = importlib.util.spec_from_file_location("correlate_runtime", SCRIPT)
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)

class RuntimeCorrelationTests(unittest.TestCase):
    def test_snapshot_resource_and_comment_class_match(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            snapshot = root / "snapshot.txt"
            snapshot.write_text(
                "Time: 2026-12-26 16:45:16 +0800\n"
                "Activity: com.ss.android.ugc.aweme.main.MainActivity\n"
                "0 | parent=-1 | depth=0 | DecorView | id=NO_ID/- | vis=VISIBLE | bounds=0,0,10,10 | click=false\n"
                "1 | parent=0 | depth=1 | android.widget.FrameLayout | id=0x7f0a18b9/gar | vis=VISIBLE | bounds=0,0,10,10 | click=false\n"
                "2 | parent=1 | depth=2 | android.view.View | id=0x7f0a18b9/gar | vis=VISIBLE | bounds=0,0,10,10 | click=false\n",
                encoding="utf-8")
            report = root / "report.json"
            report.write_text(json.dumps({
                "schema": "ultramod-inspector-static-v6",
                "input": {"file": "sample.apk", "sha256": "abc"},
                "archive": {
                    "resource_table": {"entries": [{"id": "0x7f0a18b9", "type": "id", "name": "gar"}]},
                    "dex": [{
                        "name": "classes51.dex",
                        "class_inventory": [{"descriptor": "Lcom/example/CommentServiceImpl;",
                            "superclass": "Ljava/lang/Object;", "methods": [{"name": "openPanel"}]}],
                        "resource_id_refs": [{"class": "Lcom/example/CommentServiceImpl;",
                            "method": "openPanel", "resource_id": "0x7f0a18b9",
                            "resource_name": "app:id/gar", "dex_byte_offset": 123}],
                    }],
                },
            }), encoding="utf-8")
            result = module.build_correlation(snapshot, report)
            self.assertEqual(result["snapshot"]["node_count"], 3)
            finding = next(x for x in result["findings"] if x["resource_id"] == "0x7f0a18b9")
            self.assertEqual(finding["static_resource"]["name"], "gar")
            self.assertEqual(finding["runtime_resource_name"], "gar")
            self.assertEqual(len(finding["runtime_nodes"]), 2)
            self.assertEqual(finding["dex_candidates"][0]["confidence"], "comment-named-class-and-resource-id")
            self.assertEqual(finding["runtime_nodes"][0]["ancestors"][0]["class"], "DecorView")

    def test_rejects_unknown_report_schema(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            snapshot, report = root / "snapshot.txt", root / "report.json"
            snapshot.write_text("", encoding="utf-8")
            report.write_text('{"schema":"unknown"}', encoding="utf-8")
            with self.assertRaises(ValueError): module.build_correlation(snapshot, report)

if __name__ == "__main__": unittest.main()
