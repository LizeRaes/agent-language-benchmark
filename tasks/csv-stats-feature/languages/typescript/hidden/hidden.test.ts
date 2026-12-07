import assert from "node:assert/strict";
import test from "node:test";
import { CsvStats } from "../src/stats.ts";

test("single value median", () => {
  assert.equal(new CsvStats([7]).median(), 7);
  assert.throws(() => new CsvStats([7]).sampleStdev());
});

test("unsorted median", () => {
  assert.equal(new CsvStats([9, 1, 4]).median(), 4);
});
