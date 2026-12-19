import hashlib
import math
from pathlib import Path
import tempfile
import unittest
from long_reference import ACR,LENGTHS,FILES,IO_ANCHOR,template,check_baseline,expected_metrics
from verify_long_capture import check_manifest,check_receipt
from verify_art_capture import METRICS

class StressScopeTest(unittest.TestCase):
    def setUp(self):
        self.n=LENGTHS['214s']
        self.manifest={'fixture':'214s','frames':self.n,
            'scope':'fresh synthetic duration stress; NOT a historical oracle',
            'historical_oracle':False,'physical_arm64_validated':False,'production_approved':False,
            'sample_rate':48000,'channels':2,'metrics':{k:0. for k in METRICS},
            'sha256':{f:'a'*64 for f in FILES},
            'fixture_script_sha256':hashlib.sha256(template(self.n).encode()).hexdigest()}
        self.r={**{k:'0.0' for k in METRICS},'frames':str(self.n),'rate':'48000',
            'channels':'2','sourceSha256':'a'*64,'vm':'Dalvik','arch':'x86_64',
            'sampledUsedHeapBytes':'100000000','heapLimitBytes':str(512*1024*1024),'elapsedMs':'32000'}
    def test_protected_suffix_identical(self):
        orig=(ACR/'synthetic_reference.py').read_text()
        for n in LENGTHS.values():
            edited=template(n)
            self.assertEqual(orig.split(IO_ANCHOR)[1],edited.split(IO_ANCHOR)[1])
            compile(edited,'fixture','exec')
    def test_no_arbitrary_length(self):
        with self.assertRaises(ValueError):template(50000)
    def test_copied_baseline_wrong_identity(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d); (p/FILES[0]).write_bytes(b'wrong')
            with self.assertRaises(ValueError):check_baseline(p)
    def test_reference_metrics(self):
        m=expected_metrics({'ref':-12.,'gains':[1.,2.],'shift':-1.,'peaks':[-.5,.5,.3]})
        self.assertAlmostEqual(m['valveMatchedPeakDb'],.5)
        self.assertAlmostEqual(m['tapeMatchedPeakDb'],.3)
    def test_historical_peak_receipt_convention(self):
        from verify_art_capture import FIXTURES
        expected=dict(zip(METRICS,FIXTURES['synthetic'][4]))
        actual=expected_metrics({'ref':expected['referenceLufs'],
            'gains':[expected['valveGainDb'],expected['tapeGainDb']],
            'shift':expected['commonGainDb'],
            'peaks':[expected['referencePeakDb'],expected['valveMatchedPeakDb'],expected['tapeMatchedPeakDb']]})
        self.assertEqual(expected,actual)
    def test_nonfinite_ref_rejected(self):
        with self.assertRaises(ValueError):
            expected_metrics({'ref':math.nan,'gains':[1.,2.],'shift':-1.,'peaks':[-.5,.5,.3]})
    def test_manifest_scope(self):check_manifest(self.manifest)
    def test_historical_promotion_rejected(self):
        with self.assertRaises(ValueError):check_manifest(dict(self.manifest,historical_oracle=True))
    def test_script_change_rejected(self):
        with self.assertRaises(ValueError):check_manifest(dict(self.manifest,fixture_script_sha256='b'*64))
    def test_receipt_512(self):check_receipt(self.r,self.manifest,512)
    def test_receipt_256(self):
        check_receipt(dict(self.r,heapLimitBytes=str(256*1024*1024)),self.manifest,256)
    def test_arm64_rejected(self):
        with self.assertRaises(ValueError):check_receipt(dict(self.r,arch='aarch64'),self.manifest,512)
    def test_desktop_rejected(self):
        with self.assertRaises(ValueError):check_receipt(dict(self.r,vm='OpenJDK'),self.manifest,512)
    def test_wrong_heap_rejected(self):
        with self.assertRaises(ValueError):check_receipt(self.r,self.manifest,256)
    def test_gain_mismatch_rejected(self):
        with self.assertRaises(ValueError):check_receipt(dict(self.r,valveGainDb='0.001'),self.manifest,512)
    def test_source_mismatch_rejected(self):
        with self.assertRaises(ValueError):check_receipt(dict(self.r,sourceSha256='b'*64),self.manifest,512)

if __name__=='__main__':unittest.main()
