import json
import os
import time
import zipfile
from pathlib import Path
from tempfile import TemporaryDirectory

from archive.extractor import ArchiveExtractor


def env_int(key: str, default: int) -> int:
    raw = os.environ.get(key)
    try:
        return int(raw) if raw else default
    except ValueError:
        return default


warmup = env_int("ALB_PERF_WARMUP", 3)
iters = max(1, env_int("ALB_PERF_ITERS", 10))
with TemporaryDirectory() as raw:
    root = Path(raw)
    archive = root / "pack.zip"
    payload = ("abcdefghijklmnopqrstuvwxyz" * 40).encode()
    with zipfile.ZipFile(archive, "w") as zf:
        for i in range(20):
            zf.writestr(f"n{i}.txt", payload)
    extractor = ArchiveExtractor()
    for i in range(warmup):
        dest = root / f"w{i}"
        dest.mkdir()
        extractor.extract(archive, dest)
    samples = []
    start = time.perf_counter()
    for i in range(iters):
        dest = root / f"m{i}"
        dest.mkdir()
        s = time.perf_counter()
        extractor.extract(archive, dest)
        samples.append((time.perf_counter() - s) * 1000)
    execution_ms = (time.perf_counter() - start) * 1000
samples.sort()
n = len(samples)
print(json.dumps({
    "runtime": os.environ.get("ALB_PERF_RUNTIME") or "default",
    "track": os.environ.get("ALB_PERF_TRACK") or "out_of_the_box",
    "p50_ms": samples[int(0.50 * (n - 1))],
    "p95_ms": samples[int(0.95 * (n - 1))],
    "p99_ms": samples[int(0.99 * (n - 1))],
    "throughput_ops": iters * 1000.0 / execution_ms if execution_ms else iters,
    "execution_ms": execution_ms,
}))
