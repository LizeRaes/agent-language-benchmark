import assert from "node:assert/strict";
import test from "node:test";
import { Inventory } from "../src/inventory.ts";

test("two skus stay independent", async () => {
  const inventory = new Inventory();
  inventory.stock("a", 4);
  inventory.stock("b", 6);
  const a = await Promise.all(Array.from({ length: 20 }, () => inventory.reserve("a", 1)));
  const b = await Promise.all(Array.from({ length: 20 }, () => inventory.reserve("b", 1)));
  assert.equal(a.filter(Boolean).length, 4);
  assert.equal(b.filter(Boolean).length, 6);
  assert.equal(inventory.available("missing"), 0);
});
