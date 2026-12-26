import hashlib, importlib.util, os, tempfile, unittest, zipfile
from pathlib import Path
spec=importlib.util.spec_from_file_location("recover_apk",Path(__file__).resolve().parents[1]/"android/recover_apk.py")
recover=importlib.util.module_from_spec(spec)
spec.loader.exec_module(recover)
class RecoverApkTests(unittest.TestCase):
    def test_source_version_and_badging(self):
        source=Path(__file__).resolve().parents[1]/"android/apply_patch.py"
        version,code=recover.source_version(source)
        self.assertRegex(version,r"^3\.2\.0-tvbridge\.\d+$")
        with tempfile.TemporaryDirectory() as t:
            p=Path(t)/"badging.txt"
            p.write_text(f"package: name='org.tvbridge.browser.gecko.dev' versionCode='{code}' versionName='{version}'\nnative-code: 'arm64-v8a'\n")
            recover.badging(p,source)
            p.write_text(f"package: name='other.app' versionCode='{code}' versionName='{version}'\nnative-code: 'arm64-v8a'\n")
            with self.assertRaises(SystemExit):recover.badging(p,source)
    def test_artifact_digest_and_traversal(self):
        source=Path(__file__).resolve().parents[1]/"android/apply_patch.py"
        name="app-generic-geckoIncluded-arm64-v8a-debug.apk"; data=b"synthetic APK bytes"
        with tempfile.TemporaryDirectory() as t:
            old=os.getcwd()
            try:
                os.chdir(t)
                with zipfile.ZipFile("ok.zip","w") as z:
                    z.writestr(name,data);z.writestr("SHA256SUMS",hashlib.sha256(data).hexdigest()+"  "+name+"\n")
                recover.extract("ok.zip",source)
                self.assertEqual((Path("candidate")/name).read_bytes(),data)
                import shutil
                shutil.rmtree("candidate")
                with zipfile.ZipFile("bad.zip","w") as z:
                    z.writestr(name,data);z.writestr("SHA256SUMS",hashlib.sha256(data).hexdigest()+"  "+name+"\n");z.writestr("../escape.txt","bad")
                with self.assertRaises(SystemExit):recover.extract("bad.zip",source)
            finally:os.chdir(old)
