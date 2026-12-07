import { ServiceAggregator, type Backend } from "./src/aggregator.ts";

function envInt(key: string, fallback: number): number {
  const raw = process.env[key];
  const n = raw ? Number.parseInt(raw, 10) : NaN;
  return Number.isFinite(n) ? n : fallback;
}

const warmup = envInt("ALB_PERF_WARMUP", 8);
const iters = Math.max(1, envInt("ALB_PERF_ITERS", 40));
const rawWorkload = envInt("ALB_PERF_WORKLOAD", 512);
const workload = Math.min(2000, Math.max(32, rawWorkload <= 10_000 ? rawWorkload : 512));
const runtime = process.env.ALB_PERF_RUNTIME || "default";
const track = process.env.ALB_PERF_TRACK || "out_of_the_box";
const concurrency = envInt("ALB_PERF_CONCURRENCY", 256);
const ids = Array.from({ length: workload }, (_, i) => `s${i}`);

const backend: Backend = {
  async fetch(serviceId: string) {
    await new Promise((resolve) => setTimeout(resolve, 0.05));
    return "v-" + serviceId;
  }
};
const aggregator = new ServiceAggregator(backend);
const options = { timeoutMs: 30_000, maxConcurrency: concurrency };

const start = performance.now();
await aggregator.gather(ids.slice(0, 8), options);
const startupMs = performance.now() - start;
for (let i = 0; i < warmup; i++) {
  await aggregator.gather(ids, options);
}

const samples: number[] = [];
let cancelled = 0;
const runStart = performance.now();
for (let i = 0; i < iters; i++) {
  const s = performance.now();
  const results = await aggregator.gather(ids, options);
  samples.push(performance.now() - s);
  cancelled += results.filter((row) => row.cancelled).length;
}
const executionMs = performance.now() - runStart;
samples.sort((a, b) => a - b);
const n = samples.length;
const p50 = samples[Math.floor(0.50 * (n - 1))];
const p95 = samples[Math.floor(0.95 * (n - 1))];
const p99 = samples[Math.floor(0.99 * (n - 1))];
const memory = typeof process.memoryUsage === "function" ? process.memoryUsage().heapUsed : 0;
const cpu = typeof process.cpuUsage === "function" ? process.cpuUsage() : { user: 0, system: 0 };
console.log(JSON.stringify({
  runtime,
  track,
  startup_ms: startupMs,
  cold_start_ms: startupMs,
  warm_latency_ms: p50,
  p50_ms: p50,
  p95_ms: p95,
  p99_ms: p99,
  throughput_ops: executionMs ? (iters * workload * 1000.0) / executionMs : iters * workload,
  peak_memory_bytes: memory,
  cpu_time_ms: (cpu.user + cpu.system) / 1000,
  execution_ms: executionMs,
  cancelled_ok: cancelled === 0
}));
