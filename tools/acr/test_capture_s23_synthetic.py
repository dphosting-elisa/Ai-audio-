"""Mock-device orchestration only; cannot demonstrate Android or physical-device parity."""
from argparse import Namespace
from pathlib import Path
import hashlib
import tempfile
import unittest
from unittest.mock import patch
import subprocess
import capture_s23_synthetic as c


def sha(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()


class FakeDevice:
    def __init__(self, test):
        self.test=test
        self.calls=[]
        self.pushed={}
        self.remote_files={}
        self.fail_transfer=False
        self.fail_render=False
        self.cancelled=False
        self.model='SM-S918B'
        self.space=10**9

    def identify(self):
        if not self.model.startswith('SM-S918'):
            raise ValueError('Wrong mock model')
        return {'model':self.model,'abi':'arm64-v8a','sdk':'35',
                'build_fingerprint':'MOCK-ONLY','dalvik':'/system/bin/dalvikvm64'}

    def free_bytes(self):return self.space

    def digest(self,p):
        return '0'*64 if self.fail_transfer else sha(Path(self.pushed[p]))

    def run(self,*args,timeout=30):
        self.calls.append(args)
        if args[0]=='push':
            self.pushed[args[2]]=args[1]
        if args[0]=='pull':
            Path(args[2]).write_bytes(self.remote_files[args[1]])
        return ''

    def shell(self,*args,timeout=30):
        self.calls.append(args)
        if args[0]=='/system/bin/dalvikvm64':
            if self.fail_render:raise subprocess.TimeoutExpired('mock',timeout)
            if args[-1]=='--cancel-after-first-write':
                self.cancelled=True
                return 'CANCELLATION_PROBE_PASS'
            root=args[6]
            x=self.test.i.read_bytes();y=self.test.k.read_bytes()
            self.remote_files[root+'/valve.f64']=x
            self.remote_files[root+'/tape.f64']=y
            self.remote_files[root+'/COMPLETE.properties']=(
                'vm=Dalvik MOCK\narch=aarch64\nsampledUsedHeapBytes=1\nheapLimitBytes=2\n'
                'valveSha256='+sha(self.test.i)+'\ntapeSha256='+sha(self.test.k)+'\n').encode()
            return 'RENDER_COMPLETE (host comparison still required)'
        return ''


class CaptureTests(unittest.TestCase):
    def setUp(self):
        t=tempfile.TemporaryDirectory();self.addCleanup(t.cleanup)
        self.root=Path(t.name)
        self.s,self.i,self.k,self.dex,self.jar=[self.root/n for n in ('s','i','k','d','j')]
        for n,p in enumerate((self.s,self.i,self.k,self.dex,self.jar)):
            p.write_bytes(bytes([n])*32)
        patches={'FRAMES':2,'SOURCE_SHA':sha(self.s),'I_SHA':sha(self.i),'K_SHA':sha(self.k)}
        for k,v in patches.items():
            p=patch.object(c,k,v);p.start();self.addCleanup(p.stop)
        self.a=Namespace(confirm_authorized_physical_device=True,serial='MOCK',source=self.s,
                         oracle_i=self.i,oracle_k=self.k,dex=self.dex,host_jar=self.jar,
                         dex_sha=sha(self.dex),host_jar_sha=sha(self.jar),output=self.root/'out',cleanup=True)
        self.fake=FakeDevice(self)
        self.connections=0

    def factory(self,serial):
        self.connections+=1
        return self.fake

    def call(self,success=True):
        status='ART CAPTURE NUMERICAL GATE PASS (MOCK ONLY)' if success else 'REJECT'
        with patch.object(c.subprocess,'run',return_value=subprocess.CompletedProcess([],0 if success else 2,status,'')) as p:
            out=c.capture(self.a,self.factory)
            if success and out==0:
                cmd=p.call_args.args[0]
                self.assertNotIn('--desktop-smoke',cmd)
            return out

    def test_no_consent_no_connection(self):
        self.a.confirm_authorized_physical_device=False
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.connections,0)

    def test_wrong_input_no_connection(self):
        self.s.write_bytes(b'bad')
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.connections,0)

    def test_wrong_jar_no_connection(self):
        self.a.dex_sha='0'*64
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.connections,0)

    def test_wrong_model_no_push(self):
        self.fake.model='OTHER'
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.fake.calls,[])

    def test_insufficient_space_no_push(self):
        self.fake.space=0
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.fake.calls,[])

    def test_success_only_mock(self):
        self.assertEqual(self.call(),0)
        self.assertTrue(self.fake.cancelled)
        self.assertTrue((self.a.output/'CAPTURE_REPORT.json').exists())
        self.assertFalse((self.a.output/'TRUSTED.properties').exists())
        self.assertEqual(sum(a[0]=='pull' for a in self.fake.calls),6)
        self.assertEqual(sum(a[0]=='push' for a in self.fake.calls),2)
        self.assertEqual(sum(a[0]=='rm' for a in self.fake.calls),1)

    def test_bad_transfer_no_cleanup(self):
        self.fake.fail_transfer=True
        self.assertEqual(self.call(),2)
        self.assertTrue((self.a.output/'FAILED.json').exists())
        self.assertFalse(any(a[0]=='rm' for a in self.fake.calls))

    def test_timeout_no_cleanup(self):
        self.fake.fail_render=True
        self.assertEqual(self.call(),2)
        self.assertFalse(any(a[0]=='rm' for a in self.fake.calls))

    def test_strict_verifier_failure_no_cleanup(self):
        self.assertEqual(self.call(success=False),2)
        self.assertFalse(any(a[0]=='rm' for a in self.fake.calls))

    def test_existing_output_no_connection(self):
        self.a.output.mkdir()
        with self.assertRaises(ValueError):self.call()
        self.assertEqual(self.connections,0)

    def test_bad_serial(self):
        with self.assertRaises(ValueError):c.Device('x; unwanted')


if __name__=='__main__':
    unittest.main()
