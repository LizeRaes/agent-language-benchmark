import assert from "node:assert/strict";
import test from "node:test";
import { ServiceAggregator, type Backend } from "../src/aggregator.ts";

function tracking(sleepMs: number): Backend & { peak: number; inFlight: number } {
  const state = { peak: 0, inFlight: 0 };
  const backend: Backend & { peak: number; inFlight: number } = {
    peak: 0,
    inFlight: 0,
    async fetch(_serviceId: string, signal?: AbortSignal) {
      state.inFlight += 1;
      state.peak = Math.max(state.peak, state.inFlight);
      backend.peak = state.peak;
      backend.inFlight = state.inFlight;
      try {
        await new Promise<void>((resolve, reject) => {
          const timer = setTimeout(resolve, sleepMs);
          signal?.addEventListener("abort", () => {
            clearTimeout(timer);
            reject(new Error("aborted"));
          });
        });
        return "ok";
      } finally {
        state.inFlight -= 1;
        backend.inFlight = state.inFlight;
      }
    }
  };
  return backend;
}

test("rejects non-positive options", async () => {
  const backend = tracking(0);
  await assert.rejects(() => new ServiceAggregator(backend).gather(["a"], { timeoutMs: 0, maxConcurrency: 1 }));
  await assert.rejects(() => new ServiceAggregator(backend).gather(["a"], { timeoutMs: 10, maxConcurrency: 0 }));
});

test("timeout returns promptly", async () => {
  const backend = tracking(400);
  const start = performance.now();
  const results = await new ServiceAggregator(backend).gather(["a", "b", "c", "d"], { timeoutMs: 80, maxConcurrency: 4 });
  const elapsed = performance.now() - start;
  assert.ok(elapsed < 250, `waited ${elapsed}ms`);
  assert.equal(results.length, 4);
  assert.ok(results.some((row) => row.cancelled));
});

test("never exceeds max concurrency", async () => {
  const backend = tracking(40);
  await new ServiceAggregator(backend).gather(
    Array.from({ length: 8 }, (_, i) => `s${i}`),
    { timeoutMs: 5000, maxConcurrency: 2 }
  );
  assert.ok(backend.peak <= 2, `peak ${backend.peak}`);
});
