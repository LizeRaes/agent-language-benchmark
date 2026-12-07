import assert from "node:assert/strict";
import test from "node:test";
import { CsvStats } from "../src/stats.ts";

test("existing summaries still work", () => {
  const stats = new CsvStats([1, 2, 3, 4]);
  assert.equal(stats.count(), 4);
  assert.equal(stats.min(), 1);
  assert.equal(stats.max(), 4);
  assert.equal(stats.mean(), 2.5);
});

test("median even and odd", () => {
  assert.equal(new CsvStats([3, 1, 2]).median(), 2);
  assert.equal(new CsvStats([1, 2, 3, 4]).median(), 2.5);
});

test("sample stdev", () => {
  assert.equal(new CsvStats([1, 2, 3]).sampleStdev(), 1);
});

test("empty is an error", () => {
  assert.throws(() => new CsvStats([]).mean());
});
