import tempfile
from pathlib import Path
import unittest
from verify_emulator_capture import check_emulator


class EmulatorScopeTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.runs=[Path(self.temp.name)/'r1',Path(self.temp.name)/'r2']
        for r in self.runs:
            r.mkdir()
            (r/'COMPLETE.properties').write_text('vm=Dalvik\narch=x86_64\n')
        self.meta={'serial':'emulator-5554','qemu':'1','abi':'x86_64','sdk':'34',
                   'fingerprint':'generic/sdk_gphone64_x86_64','cancellation_probe':True}
    def test_emulator_scope(self):
        check_emulator(self.meta,self.runs)
    def test_physical_rejected(self):
        with self.assertRaises(ValueError):
            check_emulator(dict(self.meta,serial='realdevice',qemu='0'),self.runs)
    def test_arm64_rejected(self):
        with self.assertRaises(ValueError):
            check_emulator(dict(self.meta,abi='arm64-v8a'),self.runs)
    def test_altered_runtime_rejected(self):
        (self.runs[1]/'COMPLETE.properties').write_text('vm=OpenJDK\narch=x86_64\n')
        with self.assertRaises(ValueError):check_emulator(self.meta,self.runs)
    def test_cancellation_required(self):
        with self.assertRaises(ValueError):
            check_emulator(dict(self.meta,cancellation_probe=False),self.runs)
    def test_duplicate_rejected(self):
        with self.assertRaises(ValueError):
            check_emulator(self.meta,[self.runs[0],self.runs[0]])
    def test_sdk_required(self):
        with self.assertRaises(ValueError):
            check_emulator(dict(self.meta,sdk='35'),self.runs)


if __name__=='__main__':unittest.main()
