"""release_checksums 单测（写好不运行，随打包/发布流程跑）。"""
import tempfile
import unittest
from pathlib import Path

import release_checksums as rc


class ReleaseChecksumsTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        (self.dir / "yingzhou.apk").write_bytes(b"fake-apk-bytes")
        (self.dir / "notes.txt").write_bytes(b"hello")

    def tearDown(self):
        self.tmp.cleanup()

    def test_generate_and_verify_roundtrip(self):
        manifest = rc.generate(
            [self.dir / "yingzhou.apk", self.dir / "notes.txt"], self.dir
        )
        self.assertEqual([a["name"] for a in manifest["artifacts"]],
                         ["notes.txt", "yingzhou.apk"])
        self.assertEqual(rc.verify(self.dir / "SHA256SUMS", self.dir), [])

    def test_tamper_detected(self):
        rc.generate([self.dir / "yingzhou.apk"], self.dir)
        (self.dir / "yingzhou.apk").write_bytes(b"tampered")
        problems = rc.verify(self.dir / "SHA256SUMS", self.dir)
        self.assertEqual(len(problems), 1)
        self.assertIn("不符", problems[0])

    def test_duplicate_basename_rejected(self):
        other = self.dir / "sub"
        other.mkdir()
        (other / "yingzhou.apk").write_bytes(b"x")
        with self.assertRaises(ValueError):
            rc.build_manifest([self.dir / "yingzhou.apk", other / "yingzhou.apk"])

    def test_empty_rejected(self):
        with self.assertRaises(ValueError):
            rc.build_manifest([])


if __name__ == "__main__":
    unittest.main()
