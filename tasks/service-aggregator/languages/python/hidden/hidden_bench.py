import json
import os
import resource
import time
from aggregator.backend import Backend
from aggregator.service_aggregator import ServiceAggregator


def env_int(key: str, default: int) -> int:
    raw = os.environ.get(key)
    if not raw:
        return default
    try:
        return int(raw)
    except ValueError:
        return default


class FastBackend(Backend):
    def fetch(self, service_id: str) -> str:
        time.sleep(0.00005)
        return "v-" + service_id


warmup = env_int("ALB_PERF_WARMUP", 8)
iters = max(1, env_int("ALB_PERF_ITERS", 40))
raw_workload = env_int("ALB_PERF_WORKLOAD", 512)
workload = min(2000, max(32, raw_workload if raw_workload <= 10_000 else 512))
runtime = os.environ.get("ALB_PERF_RUNTIME") or "default"
track = os.environ.get("ALB_PERF_TRACK") or "out_of_the_box"
concurrency = env_int("ALB_PERF_CONCURRENCY", 256)
ids = [f"s{i}" for i in range(workload)]
aggregator = ServiceAggregator(FastBackend())

start = time.perf_counter()
aggregator.gather(ids[:8], 30_000, concurrency)
startup_ms = (time.perf_counter() - start) * 1000
for _ in range(warmup):
    aggregator.gather(ids, 30_000, concurrency)

samples = []
cancelled = 0
run_start = time.perf_counter()
for _ in range(iters):
    s = time.perf_counter()
    results = aggregator.gather(ids, 30_000, concurrency)
    samples.append((time.perf_counter() - s) * 1000)
    cancelled += sum(1 for row in results if row.cancelled)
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
    "cancelled_ok": cancelled == 0,
}))
