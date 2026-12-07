import { Address } from "./src/address.ts";
import { Customer } from "./src/customer.ts";
import { LineItem } from "./src/line_item.ts";
import { Order } from "./src/order.ts";
import { Payment } from "./src/payment.ts";
import { Shop } from "./src/shop.ts";

function envInt(key: string, fallback: number): number {
  const n = Number.parseInt(process.env[key] || "", 10);
  return Number.isFinite(n) ? n : fallback;
}

const warmup = envInt("ALB_PERF_WARMUP", 5);
const iters = Math.max(1, envInt("ALB_PERF_ITERS", 20));
const workload = Math.max(1000, envInt("ALB_PERF_WORKLOAD", 10_000));
const shop = new Shop();
const order = new Order(new Customer("c", "GOLD"), [new LineItem("a", 10, 500)], new Address("US-CA"), new Payment("CARD"), "SAVE10");
for (let i = 0; i < warmup; i++) shop.price(order);
const samples: number[] = [];
const runStart = performance.now();
for (let i = 0; i < iters; i++) {
  const s = performance.now();
  for (let n = 0; n < workload; n++) shop.price(order);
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
  throughput_ops: executionMs ? (iters * workload * 1000.0) / executionMs : iters * workload,
  execution_ms: executionMs
}));
