import json
import os
import threading
import time

from inventory.stock import Inventory


def env_int(key: str, default: int) -> int:
    raw = os.environ.get(key)
    try:
        return int(raw) if raw else default
    except ValueError:
        return default


def run_once(stock: int) -> None:
    inv = Inventory()
    inv.stock("hot", stock)
    barrier = threading.Barrier(stock)
    got: list[int] = []

    def one() -> None:
        barrier.wait()
        if inv.reserve("hot", 1):
            got.append(1)

    threads = [threading.Thread(target=one) for _ in range(stock)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    if len(got) != stock:
        raise RuntimeError("oversell")


warmup = env_int("ALB_PERF_WARMUP", 8)
iters = max(1, env_int("ALB_PERF_ITERS", 40))
stock = 64
for _ in range(warmup):
    run_once(stock)
samples = []
start = time.perf_counter()
for _ in range(iters):
    s = time.perf_counter()
    run_once(stock)
    samples.append((time.perf_counter() - s) * 1000)
execution_ms = (time.perf_counter() - start) * 1000
samples.sort()
n = len(samples)
p50, p95, p99 = samples[int(0.50 * (n - 1))], samples[int(0.95 * (n - 1))], samples[int(0.99 * (n - 1))]
print(json.dumps({
    "runtime": os.environ.get("ALB_PERF_RUNTIME") or "default",
    "track": os.environ.get("ALB_PERF_TRACK") or "out_of_the_box",
    "p50_ms": p50,
    "p95_ms": p95,
    "p99_ms": p99,
    "throughput_ops": iters * stock * 1000.0 / execution_ms if execution_ms else iters * stock,
    "execution_ms": execution_ms,
}))
