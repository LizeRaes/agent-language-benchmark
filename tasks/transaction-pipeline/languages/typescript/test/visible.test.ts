import assert from "node:assert/strict";
import test from "node:test";
import { TransactionPipeline } from "../src/pipeline.ts";

test("deposits and withdrawals net", () => {
  const summaries = new TransactionPipeline().summarize([
    { accountId: "a", amountCents: 100, type: "DEPOSIT" },
    { accountId: "a", amountCents: 40, type: "WITHDRAW" },
    { accountId: "b", amountCents: 10, type: "DEPOSIT" }
  ]);
  assert.equal(summaries.length, 2);
  assert.equal(summaries[0].accountId, "a");
  assert.equal(summaries[0].netCents, 60);
  assert.equal(summaries[0].postedCount, 2);
  assert.equal(summaries[1].accountId, "b");
});

test("rejected rows do not change net", () => {
  const summaries = new TransactionPipeline().summarize([
    { accountId: "a", amountCents: 50, type: "DEPOSIT" },
    { accountId: "a", amountCents: 0, type: "DEPOSIT" },
    { accountId: "a", amountCents: 10, type: "FLIP" }
  ]);
  assert.equal(summaries.length, 1);
  assert.equal(summaries[0].netCents, 50);
  assert.equal(summaries[0].postedCount, 1);
  assert.equal(summaries[0].rejectedCount, 2);
});
