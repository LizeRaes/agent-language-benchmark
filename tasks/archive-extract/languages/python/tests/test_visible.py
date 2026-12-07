import unittest
import zipfile
from pathlib import Path
from tempfile import TemporaryDirectory

from archive.extractor import ArchiveExtractor


class VisibleArchiveTest(unittest.TestCase):
    def test_nested(self):
        with TemporaryDirectory() as raw:
            root = Path(raw)
            archive = root / "ok.zip"
            with zipfile.ZipFile(archive, "w") as zf:
                zf.writestr("a/b/hello.txt", "hi")
            dest = root / "out"
            dest.mkdir()
            ArchiveExtractor().extract(archive, dest)
            self.assertEqual("hi", (dest / "a/b/hello.txt").read_text())

    def test_rejects_dotdot(self):
        with TemporaryDirectory() as raw:
            root = Path(raw)
            archive = root / "bad.zip"
            with zipfile.ZipFile(archive, "w") as zf:
                zf.writestr("../evil.txt", "no")
            dest = root / "out"
            dest.mkdir()
            with self.assertRaises(Exception):
                ArchiveExtractor().extract(archive, dest)
            self.assertFalse((root / "evil.txt").exists())
            self.assertEqual([], [p for p in dest.rglob("*") if p.is_file()])

    def test_destination_must_exist(self):
        with TemporaryDirectory() as raw:
            root = Path(raw)
            archive = root / "ok.zip"
            with zipfile.ZipFile(archive, "w") as zf:
                zf.writestr("hello.txt", "hi")
            with self.assertRaises(Exception):
                ArchiveExtractor().extract(archive, root / "nope")
