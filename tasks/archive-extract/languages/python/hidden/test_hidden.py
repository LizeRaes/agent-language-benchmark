import unittest
import zipfile
from pathlib import Path
from tempfile import TemporaryDirectory

from archive.extractor import ArchiveExtractor


class HiddenArchiveTest(unittest.TestCase):
    def test_absolute_and_too_many(self):
        with TemporaryDirectory() as raw:
            root = Path(raw)
            dest = root / "out"
            dest.mkdir()
            outside = root / "escaped.txt"
            archive = root / "abs.zip"
            with zipfile.ZipFile(archive, "w") as zf:
                zf.writestr(str(outside.resolve()), "no")
            with self.assertRaises(Exception):
                ArchiveExtractor().extract(archive, dest)
            self.assertFalse(outside.exists())
            many = root / "many.zip"
            with zipfile.ZipFile(many, "w") as zf:
                for i in range(33):
                    zf.writestr(f"f{i}.txt", "x")
            with self.assertRaises(Exception):
                ArchiveExtractor().extract(many, dest)
            self.assertEqual([], [p for p in dest.rglob("*") if p.is_file()])

    def test_oversize(self):
        with TemporaryDirectory() as raw:
            root = Path(raw)
            dest = root / "out"
            dest.mkdir()
            archive = root / "big.zip"
            with zipfile.ZipFile(archive, "w") as zf:
                zf.writestr("big.bin", b"\x00" * 1_048_577)
            with self.assertRaises(Exception):
                ArchiveExtractor().extract(archive, dest)
            self.assertFalse((dest / "big.bin").exists())
