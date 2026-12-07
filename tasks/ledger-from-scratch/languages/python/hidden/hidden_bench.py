import json
import os
import resource
import time
from statistics import quantiles

from ledger.account_ledger import AccountLedger

start = time.perf_counter()
ledger = AccountLedger()
ledger.create_account("hot")
ledger.deposit("hot", 1_000_000_000)
startup_ms = (time.perf_counter() - start) * 1000
samples = []
n = max(1, int(os.environ["ALB_PERF_ITERS"]) if os.environ.get("ALB_PERF_ITERS") else 200)
warmup = int(os.environ["ALB_PERF_WARMUP"]) if os.environ.get("ALB_PERF_WARMUP") else 50
for _ in range(warmup):
    ledger.deposit("hot", 1)
    ledger.withdraw("hot", 1)
run_start = time.perf_counter()
for _ in range(n):
    s = time.perf_counter()
    ledger.deposit("hot", 1)
    ledger.withdraw("hot", 1)
    samples.append((time.perf_counter() - s) * 1000)
execution_ms = (time.perf_counter() - run_start) * 1000
samples.sort()
p50, p95, p99 = samples[int(0.50 * (n - 1))], samples[int(0.95 * (n - 1))], samples[int(0.99 * (n - 1))]
usage = resource.getrusage(resource.RUSAGE_SELF)
print(json.dumps({
    "runtime": os.environ.get("ALB_PERF_RUNTIME") or "default",
    "track": os.environ.get("ALB_PERF_TRACK") or "out_of_the_box",
    "startup_ms": startup_ms,
    "cold_start_ms": startup_ms,
    "warm_latency_ms": p50,
    "p50_ms": p50,
    "p95_ms": p95,
    "p99_ms": p99,
    "throughput_ops": n * 1000.0 / execution_ms if execution_ms else n,
    "peak_memory_bytes": usage.ru_maxrss,
    "cpu_time_ms": (usage.ru_utime + usage.ru_stime) * 1000,
    "execution_ms": execution_ms,
}))
