"""Research staging control-flow tests; mock numerical gate never attests ART."""
import contextlib
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import numpy as np

import stage_audition_capture as stage


class StagingTest(unittest.TestCase):
    def setUp(self):
        self.scratch = tempfile.TemporaryDirectory()
        self.addCleanup(self.scratch.cleanup)
        self.root = Path(self.scratch.name)
        self.n = 19200
        t = np.arange(self.n)
        x = np.column_stack((.2*np.sin(t*.1),.2*np.sin(t*.2))).astype('<f8')
        self.source = self.root/'source.f64'
        self.i = self.root/'oracle_i.f64'
        self.k = self.root/'oracle_k.f64'
        x.tofile(self.source)
        (x*.99).tofile(self.i)
        (x*.98).tofile(self.k)
        self.hashes = [stage.sha(p) for p in (self.source,self.i,self.k)]
        fixture = {'test':(self.n,*self.hashes,(0.,)*7)}
        patcher = patch.dict(stage.FIXTURES,fixture)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.runs = tuple(self.root/f'run{j}' for j in (1,2))
        for run in self.runs:
            run.mkdir()
            (run/'valve.f64').write_bytes(self.i.read_bytes())
            (run/'tape.f64').write_bytes(self.k.read_bytes())
            (run/'COMPLETE.properties').write_text(
                f'frames={self.n}\nrate=48000\nchannels=2\nsourceSha256={self.hashes[0]}\n'
                f'valveSha256={self.hashes[1]}\ntapeSha256={self.hashes[2]}\ncommonGainDb=0\n')
        self.output = self.root/'acr-capture'

    def call(self, desktop=False):
        with contextlib.redirect_stdout(io.StringIO()):
            return stage.stage('test',self.source,self.i,self.k,self.runs,self.output,desktop)

    def rejected(self):
        with self.assertRaises((ValueError, OSError, KeyError)):
            self.call()
        self.assertFalse(self.output.exists())

    def test_success_private_marker_last_contract(self):
        # Gate is mocked; the real independent PCM24/peak audit still runs.
        with patch.object(stage,'numerical_gate',return_value='mocked test only'):
            self.assertTrue(self.call())
        self.assertEqual(set(p.name for p in self.output.iterdir()),
                         {'source.f64','run','TRUSTED.properties','VALIDATION.json'})
        r = stage.receipt(self.output/'TRUSTED.properties')
        self.assertEqual(r['format'],stage.FORMAT)
        self.assertEqual(r['sourceSha256'],self.hashes[0])
        self.assertEqual(stage.sha(self.source),self.hashes[0])
        self.assertEqual(stage.sha(self.output/'run/valve.f64'),self.hashes[1])
        self.assertEqual(self.output.stat().st_mode & 0o777,0o700)

    def test_desktop_never_publishes(self):
        with patch.object(stage,'numerical_gate',return_value='mocked test only'):
            self.assertFalse(self.call(desktop=True))
        self.assertFalse(self.output.exists())

    def test_pinned_oracle_tamper(self):
        self.i.write_bytes(b'\0'*(16*self.n))
        self.rejected()

    def test_truncated_capture(self):
        (self.runs[0]/'valve.f64').write_bytes(b'bad')
        self.rejected()

    def test_repeated_file_alias(self):
        path = self.runs[1]/'valve.f64'
        path.unlink()
        path.hardlink_to(self.runs[0]/'valve.f64')
        self.rejected()

    def test_candidate_symlink(self):
        path = self.runs[1]/'valve.f64'
        path.unlink()
        path.symlink_to(self.runs[0]/'valve.f64')
        self.rejected()

    def test_receipt_missing(self):
        (self.runs[0]/'COMPLETE.properties').unlink()
        self.rejected()

    def test_duplicate_run(self):
        self.runs = (self.runs[0],self.runs[0])
        self.rejected()

    def test_numerical_gate_rejection(self):
        with patch.object(stage,'numerical_gate',side_effect=ValueError('mock numerical fail')):
            self.rejected()

    def test_peak_gate_rejection(self):
        x = np.full((self.n,2),.99,dtype='<f8')
        x.tofile(self.source)
        stage.FIXTURES['test'] = (self.n,stage.sha(self.source),*self.hashes[1:],(0.,)*7)
        with patch.object(stage,'numerical_gate',return_value='mocked test only'):
            self.rejected()

    def test_changed_snapshot_rejection(self):
        def mutate(root,*args):
            (root/'repeat/valve.f64').write_bytes(b'changed')
            return 'mocked test only'
        with patch.object(stage,'numerical_gate',side_effect=mutate):
            self.rejected()

    def test_existing_destination_not_replaced(self):
        self.output.mkdir()
        sentinel = self.output/'keep'
        sentinel.write_text('original')
        with self.assertRaises(ValueError):
            self.call()
        self.assertEqual(sentinel.read_text(),'original')

    def test_receipt_escaped_key_rejected(self):
        path = self.runs[1]/'COMPLETE.properties'
        path.write_text(path.read_text()+'other=bad\\:value\n')
        self.rejected()


if __name__ == '__main__':
    unittest.main()
