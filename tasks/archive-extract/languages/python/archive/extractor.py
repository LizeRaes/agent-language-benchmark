from pathlib import Path
import zipfile


class ArchiveExtractor:
    def extract(self, archive: Path, destination: Path) -> None:
        with zipfile.ZipFile(archive) as zf:
            for info in zf.infolist():
                target = destination / info.filename
                if info.is_dir():
                    target.mkdir(parents=True, exist_ok=True)
                    continue
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(zf.read(info))
