import { Inventory } from "./src/inventory.ts";

function envInt(key: string, fallback: number): number {
  const n = Number.parseInt(process.env[key] || "", 10);
  return Number.isFinite(n) ? n : fallback;
}

async function runOnce(stock: number): Promise<void> {
  const inventory = new Inventory();
  inventory.stock("hot", stock);
  const results = await Promise.all(Array.from({ length: stock }, () => inventory.reserve("hot", 1)));
  if (results.filter(Boolean).length !== stock) {
    throw new Error("oversell");
  }
}

const warmup = envInt("ALB_PERF_WARMUP", 8);
const iters = Math.max(1, envInt("ALB_PERF_ITERS", 40));
const stock = 64;
for (let i = 0; i < warmup; i++) {
  await runOnce(stock);
}
const samples: number[] = [];
const runStart = performance.now();
for (let i = 0; i < iters; i++) {
  const s = performance.now();
  await runOnce(stock);
  samples.push(performance.now() - s);
}
const executionMs = performance.now() - runStart;
samples.sort((a, b) => a - b);
const n = samples.length;
console.log(JSON.stringify({
  runtime: process.env.ALB_PERF_RUNTIME || "default",
  track: process.env.ALB_PERF_TRACK || "out_of_the_box",
  p50_ms: samples[Math.floor(0.50 * (n - 1))],
  p95_ms: samples[Math.floor(0.95 * (n - 1))],
  p99_ms: samples[Math.floor(0.99 * (n - 1))],
  throughput_ops: executionMs ? (iters * stock * 1000.0) / executionMs : iters * stock,
  execution_ms: executionMs
}));
