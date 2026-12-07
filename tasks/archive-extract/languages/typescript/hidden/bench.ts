import { mkdtempSync, mkdirSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { ArchiveExtractor } from "./src/extractor.ts";
import { writeZip } from "./src/zip_store.ts";

function envInt(key: string, fallback: number): number {
  const n = Number.parseInt(process.env[key] || "", 10);
  return Number.isFinite(n) ? n : fallback;
}

const warmup = envInt("ALB_PERF_WARMUP", 3);
const iters = Math.max(1, envInt("ALB_PERF_ITERS", 10));
const root = mkdtempSync(join(tmpdir(), "alb-zipb-"));
const zip = join(root, "pack.zip");
const payload = "abcdefghijklmnopqrstuvwxyz".repeat(40);
writeFileSync(zip, writeZip(Array.from({ length: 20 }, (_, i) => ({ name: `n${i}.txt`, body: payload }))));
const extractor = new ArchiveExtractor();
for (let i = 0; i < warmup; i++) {
  const dest = join(root, `w${i}`);
  mkdirSync(dest);
  extractor.extract(zip, dest);
}
const samples: number[] = [];
const runStart = performance.now();
for (let i = 0; i < iters; i++) {
  const dest = join(root, `m${i}`);
  mkdirSync(dest);
  const s = performance.now();
  extractor.extract(zip, dest);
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
  throughput_ops: executionMs ? (iters * 1000.0) / executionMs : iters,
  execution_ms: executionMs
}));
