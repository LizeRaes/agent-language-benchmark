import assert from "node:assert/strict";
import test from "node:test";
import { TransactionPipeline, type AccountSummary, type Transaction } from "../src/pipeline.ts";

function reference(txs: Transaction[]): AccountSummary[] {
  const acc = new Map<string, { net: number; posted: number; rejected: number }>();
  for (const tx of txs) {
    const accountId = !tx.accountId || !String(tx.accountId).trim() ? "" : tx.accountId;
    const row = acc.get(accountId) ?? { net: 0, posted: 0, rejected: 0 };
    const valid = Boolean(tx.accountId && String(tx.accountId).trim()) && tx.amountCents > 0 && (tx.type === "DEPOSIT" || tx.type === "WITHDRAW");
    if (!valid) {
      row.rejected += 1;
    } else {
      row.posted += 1;
      row.net += tx.type === "DEPOSIT" ? tx.amountCents : -tx.amountCents;
    }
    acc.set(accountId, row);
  }
  return [...acc.entries()]
    .sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))
    .map(([accountId, row]) => ({
      accountId,
      netCents: row.net,
      postedCount: row.posted,
      rejectedCount: row.rejected
    }));
}

test("empty", () => {
  assert.deepEqual(new TransactionPipeline().summarize([]), []);
});

test("overdraft is allowed", () => {
  const summaries = new TransactionPipeline().summarize([{ accountId: "a", amountCents: 10, type: "WITHDRAW" }]);
  assert.equal(summaries[0].netCents, -10);
});

test("blank account groups as empty string", () => {
  const summaries = new TransactionPipeline().summarize([
    { accountId: "  ", amountCents: 10, type: "DEPOSIT" },
    { accountId: "", amountCents: 5, type: "DEPOSIT" }
  ]);
  assert.equal(summaries.length, 1);
  assert.equal(summaries[0].accountId, "");
  assert.equal(summaries[0].rejectedCount, 2);
});

test("sort is lexicographic", () => {
  const summaries = new TransactionPipeline().summarize([
    { accountId: "c", amountCents: 1, type: "DEPOSIT" },
    { accountId: "a", amountCents: 1, type: "DEPOSIT" },
    { accountId: "b", amountCents: 1, type: "DEPOSIT" }
  ]);
  assert.deepEqual(summaries.map((row) => row.accountId), ["a", "b", "c"]);
});

test("large deterministic batch", () => {
  const txs: Transaction[] = [];
  for (let i = 0; i < 5000; i++) {
    txs.push({ accountId: `acc-${i % 17}`, amountCents: 1 + (i % 9), type: i % 3 === 0 ? "WITHDRAW" : "DEPOSIT" });
    if (i % 11 === 0) {
      txs.push({ accountId: `acc-${i % 17}`, amountCents: 0, type: "DEPOSIT" });
    }
  }
  const got = new TransactionPipeline().summarize(txs);
  const expected = reference(txs);
  assert.equal(got.length, expected.length);
  for (let i = 0; i < expected.length; i++) {
    assert.deepEqual(got[i], expected[i]);
  }
});
