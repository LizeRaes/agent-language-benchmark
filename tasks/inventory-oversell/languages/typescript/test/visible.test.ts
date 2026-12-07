import assert from "node:assert/strict";
import test from "node:test";
import { Inventory } from "../src/inventory.ts";

test("sequential reserve", async () => {
  const inventory = new Inventory();
  inventory.stock("sku", 5);
  assert.equal(await inventory.reserve("sku", 3), true);
  assert.equal(inventory.available("sku"), 2);
  assert.equal(await inventory.reserve("sku", 3), false);
});

test("concurrent reserves do not oversell", async () => {
  const inventory = new Inventory();
  inventory.stock("widget", 8);
  const results = await Promise.all(Array.from({ length: 32 }, () => inventory.reserve("widget", 1)));
  assert.equal(results.filter(Boolean).length, 8);
  assert.equal(inventory.available("widget"), 0);
  assert.equal(inventory.reserved("widget"), 8);
});
