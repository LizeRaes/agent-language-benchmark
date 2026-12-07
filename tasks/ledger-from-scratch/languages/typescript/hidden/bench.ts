import { AccountLedger } from "./src/ledger.ts";

const start = performance.now();
const ledger = new AccountLedger();
ledger.createAccount("hot");
ledger.deposit("hot", 1_000_000_000);
const startupMs = performance.now() - start;
const n = Math.max(1, Number.parseInt(process.env.ALB_PERF_ITERS || "200", 10) || 200);
const warmup = Number.parseInt(process.env.ALB_PERF_WARMUP || "50", 10) || 50;
for (let i = 0; i < warmup; i++) {
  ledger.deposit("hot", 1);
  ledger.withdraw("hot", 1);
}
const samples: number[] = [];
const runStart = performance.now();
for (let i = 0; i < n; i++) {
  const s = performance.now();
  ledger.deposit("hot", 1);
  ledger.withdraw("hot", 1);
  samples.push(performance.now() - s);
}
const executionMs = performance.now() - runStart;
samples.sort((a, b) => a - b);
const p50 = samples[Math.floor(0.50 * (n - 1))];
const p95 = samples[Math.floor(0.95 * (n - 1))];
const p99 = samples[Math.floor(0.99 * (n - 1))];
const memory = typeof process.memoryUsage === "function" ? process.memoryUsage().heapUsed : 0;
const cpu = typeof process.cpuUsage === "function" ? process.cpuUsage() : { user: 0, system: 0 };
console.log(JSON.stringify({
  runtime: process.env.ALB_PERF_RUNTIME || "default",
  track: process.env.ALB_PERF_TRACK || "out_of_the_box",
  startup_ms: startupMs,
  cold_start_ms: startupMs,
  warm_latency_ms: p50,
  p50_ms: p50,
  p95_ms: p95,
  p99_ms: p99,
  throughput_ops: executionMs ? (n * 1000.0) / executionMs : n,
  peak_memory_bytes: memory,
  cpu_time_ms: (cpu.user + cpu.system) / 1000,
  execution_ms: executionMs
}));
