import io, tempfile, unittest, zipfile
from pathlib import Path
from build_candidate import inspect_aar, sha256, CLASSES

class TestAar(unittest.TestCase):
    def setUp(self): self.tmp=tempfile.TemporaryDirectory(); self.p=Path(self.tmp.name)/'fake.aar'
    def tearDown(self): self.tmp.cleanup()
    def make(self, native=True, classes=CLASSES):
        jar=io.BytesIO()
        with zipfile.ZipFile(jar,'w') as z:
            for name in classes: z.writestr(f'com/k2fsa/sherpa/onnx/{name}.class',b'fixture, not executable')
        with zipfile.ZipFile(self.p,'w') as z:
            z.writestr('classes.jar',jar.getvalue())
            if native: z.writestr('jni/arm64-v8a/libsherpa-onnx-jni.so',b'fixture, not executable')
    def test_missing(self):
        with self.assertRaises(ValueError): inspect_aar(self.p)
    def test_hash(self):
        self.make()
        with self.assertRaisesRegex(ValueError,'mismatch'): inspect_aar(self.p)
    def test_structure(self):
        self.make(); self.assertEqual(inspect_aar(self.p,sha256(self.p)),sha256(self.p))
    def test_abi(self):
        self.make(native=False)
        with self.assertRaisesRegex(ValueError,'JNI missing'): inspect_aar(self.p,sha256(self.p))
    def test_classes(self):
        self.make(classes=CLASSES[:-1])
        with self.assertRaisesRegex(ValueError,'API missing'): inspect_aar(self.p,sha256(self.p))
    def test_bad_zip(self):
        self.p.write_bytes(b'bad zip')
        with self.assertRaises(zipfile.BadZipFile): inspect_aar(self.p,sha256(self.p))
if __name__=='__main__': unittest.main()
