"""Private recovery guard tests; no full-song or network access."""
from pathlib import Path
from argparse import Namespace
import tempfile
import unittest
from unittest.mock import patch
import recover_full_oracles_private as r


class FullRecoveryTest(unittest.TestCase):
    def test_instrument_only_io(self):
        orig="p=Path('/mnt/data'); src=p/'a.wav'\nN=len(x); block=sr*15\nfor name,y in ys.items():\n y*=common\n out=p/'a.wav'; sf.write(out,y,sr,subtype='PCM_24')\n"
        instrumented=r.instrument(orig,Path('/private'))
        recovered=instrumented.replace("p=Path('/private')","p=Path('/mnt/data')").replace("x.astype('<f8',copy=False).tofile(p/'source.f64'); ","").replace(" y.astype('<f8',copy=False).tofile(p/(name+'_py.f64'))\n","")
        self.assertEqual(recovered,orig)
        compile(instrumented,'mock','exec')

    def test_duplicate_or_missing_anchor_rejected(self):
        with self.assertRaises(ValueError):r.instrument("p=Path('/mnt/data')",Path('/private'))
        with self.assertRaises(ValueError):r.instrument("p=Path('/mnt/data')\np=Path('/mnt/data')",Path('/private'))

    def test_unpinned_zip_rejected(self):
        with tempfile.TemporaryDirectory() as td:
            p=Path(td)/'bad.zip';p.write_bytes(b'bad')
            with self.assertRaises(ValueError):r.archive_contents(p)

    def test_synthetic_failure_before_private_input_access(self):
        with tempfile.TemporaryDirectory() as td:
            root=Path(td)
            a=Namespace(fixture='id',archive=root/'fake',inputs=root/'not_present',output=root/'out',timeout=90)
            manifest=b'{"Id_Do_It_All":{"input":{"filename":"NEVER_READ.wav"}}}'
            with patch.object(r,'verify_pins'),patch.object(r.md,'version',side_effect=lambda p:r.PACKAGES[p]),patch.object(r,'archive_contents',return_value={'verification/audio_manifest.json':manifest}),patch.object(r,'exact_synthetic',side_effect=ValueError('synthetic mismatch')):
                with self.assertRaisesRegex(ValueError,'synthetic mismatch'):r.recover(a)
            self.assertFalse(a.output.exists())

if __name__=='__main__':unittest.main()
