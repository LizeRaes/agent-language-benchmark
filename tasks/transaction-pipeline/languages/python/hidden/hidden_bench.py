import json
import os
import resource
import time

from pipeline.models import Transaction
from pipeline.transaction_pipeline import TransactionPipeline


def env_int(key: str, default: int) -> int:
    raw = os.environ.get(key)
    if not raw:
        return default
    try:
        return int(raw)
    except ValueError:
        return default


warmup = env_int("ALB_PERF_WARMUP", 3)
iters = max(1, env_int("ALB_PERF_ITERS", 5))
workload = max(1000, env_int("ALB_PERF_WORKLOAD", 1_000_000))
runtime = os.environ.get("ALB_PERF_RUNTIME") or "default"
track = os.environ.get("ALB_PERF_TRACK") or "out_of_the_box"
txs = [
    Transaction(f"acc-{i % 1024}", 1 + (i % 99), "DEPOSIT" if i % 2 == 0 else "WITHDRAW")
    for i in range(workload)
]
pipeline = TransactionPipeline()

start = time.perf_counter()
pipeline.summarize(txs[:32])
startup_ms = (time.perf_counter() - start) * 1000
for _ in range(warmup):
    pipeline.summarize(txs)

samples = []
correct = True
run_start = time.perf_counter()
for _ in range(iters):
    s = time.perf_counter()
    summaries = pipeline.summarize(txs)
    samples.append((time.perf_counter() - s) * 1000)
    if summaries is None or len(summaries) != 1024:
        correct = False
execution_ms = (time.perf_counter() - run_start) * 1000
samples.sort()
n = len(samples)
p50, p95, p99 = samples[int(0.50 * (n - 1))], samples[int(0.95 * (n - 1))], samples[int(0.99 * (n - 1))]
usage = resource.getrusage(resource.RUSAGE_SELF)
print(json.dumps({
    "runtime": runtime,
    "track": track,
    "startup_ms": startup_ms,
    "cold_start_ms": startup_ms,
    "warm_latency_ms": p50,
    "p50_ms": p50,
    "p95_ms": p95,
    "p99_ms": p99,
    "throughput_ops": iters * workload * 1000.0 / execution_ms if execution_ms else iters * workload,
    "peak_memory_bytes": usage.ru_maxrss,
    "cpu_time_ms": (usage.ru_utime + usage.ru_stime) * 1000,
    "execution_ms": execution_ms,
    "correct": correct,
}))
