"""Regression tests of the orchestration/receipt gate only."""
import math
import unittest
from audit_profiles import validate_receipt, verify_environment


class ReceiptTests(unittest.TestCase):
    def setUp(self):
        self.h='a'*64
        self.good={'sha256':self.h,'independent_16x_peak_dbfs':-2.,
                   'pcm24_readback_16x_peak_dbfs':-2.001,
                   'pcm24_max_error_lsb':.99,'peak_gate_pass':True}
    def test_valid(self):validate_receipt(self.good,self.h)
    def test_wrong_hash(self):
        with self.assertRaises(ValueError):validate_receipt(dict(self.good,sha256='b'*64),self.h)
    def test_nonfinite(self):
        with self.assertRaises(ValueError):validate_receipt(dict(self.good,independent_16x_peak_dbfs=math.nan),self.h)
    def test_lsb(self):
        with self.assertRaises(ValueError):validate_receipt(dict(self.good,pcm24_max_error_lsb=1.1),self.h)
    def test_false_pass(self):
        with self.assertRaises(ValueError):validate_receipt(dict(self.good,pcm24_readback_16x_peak_dbfs=-.99),self.h)
    def test_valid_rejection(self):
        validate_receipt(dict(self.good,pcm24_readback_16x_peak_dbfs=-.99,peak_gate_pass=False),self.h)
    def test_unchanged_audit_and_versions(self):verify_environment()


if __name__=='__main__':unittest.main()
