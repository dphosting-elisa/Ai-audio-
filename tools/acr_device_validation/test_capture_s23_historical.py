"""Mock-only regression tests. No device connection, numeric parity or production claim."""
from argparse import Namespace
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import capture_s23_historical as c


def digest(p):return hashlib.sha256(p.read_bytes()).hexdigest()


class FakeDevice:
    def __init__(self,test):
        self.test=test;self.calls=[];self.pushed={};self.files={};self.fail=False
        self.qemu='';self.fingerprint='MOCK-ONLY';self.space=10**9;self.cancel=True

    def identify(self):
        return {'model':'SM-S918B','abi':'arm64-v8a','sdk':'35',
                'build_fingerprint':self.fingerprint,'dalvik':'/system/bin/dalvikvm64'}
    def get(self,k):return self.qemu
    def free_bytes(self):return self.space
    def digest(self,p):return '0'*64 if self.fail else digest(Path(self.pushed[p]))
    def run(self,*args,timeout=30):
        self.calls.append(args)
        if args[0]=='push':self.pushed[args[2]]=args[1]
        if args[0]=='pull':Path(args[2]).write_bytes(self.files[args[1]])
        return ''
    def shell(self,*args,timeout=30):
        self.calls.append(args)
        if args[0]=='/system/bin/dalvikvm64':
            if args[-1]=='--cancel-after-first-write':return 'CANCELLATION_PROBE_PASS' if self.cancel else 'failure'
            run=args[6];t=self.test
            self.files[run+'/valve.f64']=t.i.read_bytes()
            self.files[run+'/tape.f64']=t.k.read_bytes()
            self.files[run+'/COMPLETE.properties']=(
                'vm=Dalvik MOCK\narch=aarch64\nframes=2\nsourceSha256='+digest(t.s)+'\n'
                'sampledUsedHeapBytes=1\nheapLimitBytes=536870912\nvalveSha256='+digest(t.i)+
                '\ntapeSha256='+digest(t.k)+'\n').encode()
            return 'RENDER_COMPLETE (host comparison still required)'
        return ''


class FullCaptureTest(unittest.TestCase):
    def setUp(self):
        temp=tempfile.TemporaryDirectory();self.addCleanup(temp.cleanup);self.root=Path(temp.name)
        self.s,self.i,self.k,self.dex,self.jar=[self.root/n for n in ('s','i','k','d','j')]
        for j,p in enumerate((self.s,self.i,self.k,self.dex,self.jar)):p.write_bytes(bytes([j])*32)
        patcher=patch.dict(c.FIXTURES,{'one':(2,digest(self.s),digest(self.i),digest(self.k),())})
        patcher.start();self.addCleanup(patcher.stop)
        self.prior=self.root/'synthetic_report.json'
        self.meta={'fixture':'synthetic','source_sha256':c.FIXTURES['synthetic'][1],
            'strict_numerical_gate_pass':True,'cancellation_probe_pass':True,'production_approved':False,
            'status':'synthetic standalone numerical gate passed; other gates outstanding',
            'dex_sha256':digest(self.dex),'host_jar_sha256':digest(self.jar),
            'device_claims':{'model':'SM-S918B','abi':'arm64-v8a','sdk':'35','build_fingerprint':'MOCK-ONLY'}}
        self.write_prior()
        self.a=Namespace(fixture='one',serial='MOCK',confirm_authorized_physical_device=True,
            confirm_same_device_as_synthetic=True,source=self.s,oracle_i=self.i,oracle_k=self.k,dex=self.dex,
            host_jar=self.jar,dex_sha=digest(self.dex),host_jar_sha=digest(self.jar),
            synthetic_report=self.prior,output=self.root/'out',cleanup=True)
        self.fake=FakeDevice(self);self.connections=0;self.commands=[]
    def write_prior(self):self.prior.write_text(json.dumps(self.meta))
    def factory(self,serial):self.connections+=1;return self.fake
    def call(self,ok=True):
        def verify(cmd,**kw):
            self.commands.append(cmd)
            return subprocess.CompletedProcess(cmd,0 if ok else 2,'ART CAPTURE NUMERICAL GATE PASS (MOCK ONLY)' if ok else 'REJECT','')
        return c.capture(self.a,self.factory,verify)
    def test_wrong_oracle_before_adb(self):
        self.i.write_bytes(b'bad')
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.connections,0)
    def test_consent_before_adb(self):
        self.a.confirm_same_device_as_synthetic=False
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.connections,0)
    def test_no_synthetic_pass_before_adb(self):
        self.meta['strict_numerical_gate_pass']=False;self.write_prior()
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.connections,0)
    def test_same_dex_required(self):
        self.meta['dex_sha256']='0'*64;self.write_prior()
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.connections,0)
    def test_fingerprint_reject(self):
        self.fake.fingerprint='OTHER'
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.fake.calls,[])
    def test_qemu_reject(self):
        self.fake.qemu='1'
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.fake.calls,[])
    def test_storage_reject(self):
        self.fake.space=0
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.fake.calls,[])
    def test_success_mock_only(self):
        self.assertEqual(self.call(),0)
        self.assertEqual(len(self.commands),1)
        self.assertEqual(self.commands[0][2],'one')
        self.assertNotIn('--desktop-smoke',self.commands[0])
        report=json.loads((self.a.output/'CAPTURE_REPORT.json').read_text())
        self.assertTrue(report['strict_numerical_gate_pass'])
        self.assertFalse(report['production_approved'])
        self.assertFalse(report['staging_authorized'])
        self.assertFalse((self.a.output/'TRUSTED.properties').exists())
        self.assertEqual(sum(x[0]=='push' for x in self.fake.calls),2)
        self.assertEqual(sum(x[0]=='pull' for x in self.fake.calls),6)
        self.assertEqual(sum(x[0]=='rm' for x in self.fake.calls),1)
    def test_transfer_failure_preserved(self):
        self.fake.fail=True;self.assertEqual(self.call(),2)
        self.assertTrue((self.a.output/'FAILED.json').exists())
        self.assertFalse(any(x[0]=='rm' for x in self.fake.calls))
    def test_cancel_failure_preserved(self):
        self.fake.cancel=False;self.assertEqual(self.call(),2)
        self.assertFalse(any(x[0]=='rm' for x in self.fake.calls))
    def test_verifier_failure_preserved(self):
        self.assertEqual(self.call(ok=False),2)
        self.assertFalse(any(x[0]=='rm' for x in self.fake.calls))

if __name__=='__main__':unittest.main()
