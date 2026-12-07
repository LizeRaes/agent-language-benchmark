import { TransactionPipeline, type Transaction } from "./src/pipeline.ts";

function envInt(key: string, fallback: number): number {
  const raw = process.env[key];
  const n = raw ? Number.parseInt(raw, 10) : NaN;
  return Number.isFinite(n) ? n : fallback;
}

const warmup = envInt("ALB_PERF_WARMUP", 3);
const iters = Math.max(1, envInt("ALB_PERF_ITERS", 5));
const workload = Math.max(1000, envInt("ALB_PERF_WORKLOAD", 1_000_000));
const runtime = process.env.ALB_PERF_RUNTIME || "default";
const track = process.env.ALB_PERF_TRACK || "out_of_the_box";
const txs: Transaction[] = Array.from({ length: workload }, (_, i) => ({
  accountId: `acc-${i % 1024}`,
  amountCents: 1 + (i % 99),
  type: (i & 1) === 0 ? "DEPOSIT" : "WITHDRAW"
}));
const pipeline = new TransactionPipeline();

const start = performance.now();
pipeline.summarize(txs.slice(0, 32));
const startupMs = performance.now() - start;
for (let i = 0; i < warmup; i++) {
  pipeline.summarize(txs);
}

const samples: number[] = [];
let correct = true;
const runStart = performance.now();
for (let i = 0; i < iters; i++) {
  const s = performance.now();
  const summaries = pipeline.summarize(txs);
  samples.push(performance.now() - s);
  if (!summaries || summaries.length !== 1024) {
    correct = false;
  }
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
  correct
}));
