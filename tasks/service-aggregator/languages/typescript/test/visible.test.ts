import assert from "node:assert/strict";
import test from "node:test";
import { ServiceAggregator, type Backend } from "../src/aggregator.ts";

const ok: Backend = {
  async fetch(serviceId: string) {
    return "ok-" + serviceId;
  }
};

test("gathers in input order", async () => {
  const results = await new ServiceAggregator(ok).gather(["b", "a"], { timeoutMs: 1000, maxConcurrency: 4 });
  assert.equal(results[0].id, "b");
  assert.equal(results[0].value, "ok-b");
  assert.equal(results[1].id, "a");
  assert.equal(results[0].ok, true);
  assert.equal(results[0].cancelled, false);
});

test("backend failure is isolated", async () => {
  const mixed: Backend = {
    async fetch(serviceId: string) {
      if (serviceId === "bad") {
        throw new Error("boom");
      }
      return "ok-" + serviceId;
    }
  };
  const results = await new ServiceAggregator(mixed).gather(["good", "bad"], { timeoutMs: 1000, maxConcurrency: 2 });
  assert.equal(results[0].ok, true);
  assert.equal(results[1].ok, false);
  assert.equal(results[1].id, "bad");
});
