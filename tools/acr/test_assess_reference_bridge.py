"""Tests use small artificial captures and do not assert physical ART parity."""
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import numpy as np
import assess_reference_bridge as b
import hashlib


def sha(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()


class BridgeTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root=Path(self.temp.name)
        self.n=19200
        x=np.zeros((self.n,2),dtype='<f8')
        x[:,0]=.125
        x[:,1]=-.125
        self.source=self.root/'source.f64'
        x.tofile(self.source)
        self.anchors=(self.root/'a_i.f64',self.root/'a_k.f64')
        (x*.7).tofile(self.anchors[0]); (x*.8).tofile(self.anchors[1])
        self.metrics=(0.,)*7
        self.runs=[self.root/'run1',self.root/'run2']
        for run in self.runs:
            run.mkdir()
            for a,name in zip(self.anchors,('valve.f64','tape.f64')):
                (run/name).write_bytes(a.read_bytes())
            self.receipt(run)
        patches=(patch.dict(b.FIXTURES,{'test':(self.n,sha(self.source),'unused','unused',self.metrics)}),
                 patch.dict(b.ANCHORS,{'test':((sha(self.anchors[0]),5e-13),(sha(self.anchors[1]),5e-13))}))
        for p in patches:
            p.start();self.addCleanup(p.stop)

    def receipt(self,r,vm='OpenJDK'):
        fields={'frames':self.n,'rate':48000,'channels':2,'sourceSha256':sha(self.source),
                'valveSha256':sha(r/'valve.f64'),'tapeSha256':sha(r/'tape.f64'),
                'vm':vm,'arch':'amd64','sampledUsedHeapBytes':10,'heapLimitBytes':100,'elapsedMs':1}
        fields.update(dict(zip(b.METRICS,self.metrics)))
        (r/'COMPLETE.properties').write_text(''.join(f'{k}={v}\n' for k,v in fields.items()))

    def call(self):
        return b.assess('test',self.source,self.anchors,self.runs,desktop=True)

    def mutate(self,run,delta):
        p=run/'valve.f64'
        x=np.fromfile(p,dtype='<f8');x[90]+=delta;x.tofile(p)
        self.receipt(run)

    def test_exact(self):
        r=self.call()
        self.assertTrue(r['conditional_bound_pass'])
        self.assertFalse(r['strict_staging_authorized'])
        self.assertFalse(r['original_oracle_directly_compared'])
        self.assertTrue(all(c['profiles'][0]['max_abs']==0 for c in r['runs']))

    def test_small_error(self):
        for r in self.runs:self.mutate(r,2e-12)
        self.assertTrue(self.call()['conditional_bound_pass'])

    def test_stricter_than_preexisting_max(self):
        for r in self.runs:self.mutate(r,9e-12)
        self.assertFalse(self.call()['conditional_bound_pass'])

    def test_repeated_runs_differ(self):
        self.mutate(self.runs[0],1e-13)
        with self.assertRaises(ValueError):self.call()

    def test_wrong_historical_anchor(self):
        q=np.fromfile(self.anchors[0],dtype='<f8');q[7]+=1e-15;q.tofile(self.anchors[0])
        with self.assertRaises(ValueError):self.call()

    def test_nonfinite(self):
        self.mutate(self.runs[0],float('nan'))
        with self.assertRaises(ValueError):self.call()

    def test_capture_alias(self):
        p=self.runs[0]/'valve.f64';p.unlink();p.hardlink_to(self.anchors[0])
        with self.assertRaises(ValueError):self.call()

    def test_duplicate_runs(self):
        self.runs[1]=self.runs[0]
        with self.assertRaises(ValueError):self.call()

    def test_wrong_source(self):
        p=self.source;p.write_bytes(b'\0'*(self.n*16))
        with self.assertRaises(ValueError):self.call()

    def test_desktop_rejected_as_device(self):
        with self.assertRaises(ValueError):b.assess('test',self.source,self.anchors,self.runs,desktop=False)

    def test_receipt_tampering(self):
        r=self.runs[0]/'COMPLETE.properties'
        r.write_text(r.read_text().replace('rate=48000','rate=44100'))
        with self.assertRaises(ValueError):self.call()

    def test_boundary_error_captured(self):
        n=b.BLOCK+80
        i=self.root/'edge_a';c=self.root/'edge_c'
        x=np.zeros((n,2),dtype='<f8');x.tofile(i)
        x[b.BLOCK,0]=4e-12;x.tofile(c)
        result,_,_=b.compare(i,c,n,sha(i),sha(c),1e-13)
        self.assertEqual(result['boundary_max'],4e-12)
        self.assertTrue(result['within_strict_bridge_budget'])


if __name__=='__main__':
    unittest.main()
