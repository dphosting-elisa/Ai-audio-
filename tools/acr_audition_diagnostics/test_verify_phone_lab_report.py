import unittest
from pathlib import Path
from verify_phone_lab_report import review

REPORT=(Path(__file__).resolve().parents[2]/"docs/acr-validation-evidence/phase2h-initial-emulator-app-report.txt").read_text()

class ReviewTests(unittest.TestCase):
    def test_emulator(self):
        result=review(REPORT,True)
        self.assertEqual(result["audition_anchor_admission"],"16-second synthetic")
        self.assertFalse(result["production_approved"])
    def test_device_claim(self):
        with self.assertRaises(ValueError): review(REPORT)
    def test_tampered_hash(self):
        with self.assertRaises(ValueError): review(REPORT.replace("7fee1e6e960c7dce620f1ce6120670d0e556249a258a8c47875ffb07177ac1b9","0"*64),True)
    def test_bad_device_gate(self):
        with self.assertRaises(ValueError): review(REPORT.replace("longSyntheticAnchorHashes=PASS","longSyntheticAnchorHashes=FAIL"),True)
    def test_false_production_claim(self):
        with self.assertRaises(ValueError): review(REPORT.replace("productionApproved=false","productionApproved=true"),True)
    def test_partial(self):
        with self.assertRaises(ValueError): review(REPORT.split("fixture=274-second synthetic")[0],True)
    def test_bad_lufs(self):
        with self.assertRaises(ValueError): review(REPORT.replace("originalLufs=-6.725957054725534","originalLufs=-7.725957054725534"),True)
    def test_oversized_heap(self):
        with self.assertRaises(ValueError): review(REPORT.replace("sampledUsedHeapBytes=199503136","sampledUsedHeapBytes=999503136"),True)

if __name__ == "__main__":
    unittest.main()
