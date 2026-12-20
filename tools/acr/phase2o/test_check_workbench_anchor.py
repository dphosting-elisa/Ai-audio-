import unittest
from check_workbench_anchor import ANCHOR, check

def constructed_test_report():
    # A constructed control, NOT an actual Workbench capture.
    gate = "deviceChecks=PASS\nsyntheticAnchorHashes=PASS\narch=aarch64\n"
    a = {k:v for k,v in ANCHOR.items() if k!="label"}
    a.update(captureIntegrity="PASS",sourceSnapshotUnchanged="true",auditionAdmission="PASS",productionApproved="false",arch="aarch64")
    return gate+"--- Audition ---\n"+''.join(f"{k}={v}\n" for k,v in a.items())

class GateTest(unittest.TestCase):
    def test_identity(self):
        r=check(constructed_test_report())
        self.assertEqual(r["status"],"ANCHOR_BOUND_PASS")
        self.assertFalse(r["directDevicePythonComparison"])
        self.assertFalse(r["productionApproved"])
    def test_unbound(self):
        self.assertEqual(check(constructed_test_report().replace(ANCHOR["sourceSha256"],"a"*64))["status"],"UNBOUND_SOURCE")
    def test_wrong_candidate(self):
        self.assertEqual(check(constructed_test_report().replace(ANCHOR["tapeSha256"],"b"*64))["status"],"ANCHOR_MISMATCH")
    def test_wrong_wav(self):
        self.assertEqual(check(constructed_test_report().replace(ANCHOR["import.wavSha256"],"c"*64))["status"],"ANCHOR_MISMATCH")
    def test_duplicate(self):
        self.assertEqual(check(constructed_test_report()+"frames=13198080\n")["status"],"REJECTED_REPORT")
    def test_equal_runtime_repeat(self):
        self.assertEqual(check(constructed_test_report()+"arch=aarch64\n")["status"],"ANCHOR_BOUND_PASS")
        self.assertEqual(check(constructed_test_report()+"arch=x86_64\n")["status"],"REJECTED_REPORT")
    def test_bad_gate(self):
        self.assertEqual(check(constructed_test_report().replace("deviceChecks=PASS","deviceChecks=FAIL"))["status"],"REJECTED_REPORT")
    def test_export(self):
        e={"export.profile":"HYBRID_K","export.f64Sha256":ANCHOR["tapeSha256"],"export.frames":ANCHOR["frames"],"export.bits":"24",
           "export.quantisation":"nearest-even; no dither; no clamp","export.localReadback":"PASS","export.destinationReadback":"PASS",
           "exportVerification":"PASS","productionApproved":"false","export.wavSha256":"2"*64,"export.maxAbsError":"5.96e-8"}
        r=constructed_test_report()+"--- Export ---\n"+''.join(f"{k}={v}\n" for k,v in e.items())
        self.assertEqual(check(r)["reportedExportVerification"],"PASS")
        self.assertEqual(check(r.replace("5.96e-8","6.0e-8"))["status"],"REJECTED_REPORT")
        self.assertEqual(check(r.replace("export.f64Sha256="+ANCHOR["tapeSha256"],"export.f64Sha256="+ANCHOR["valveSha256"]))["status"],"REJECTED_REPORT")

if __name__=="__main__":
    unittest.main()
