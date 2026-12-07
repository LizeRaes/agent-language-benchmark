import assert from "node:assert/strict";
import test from "node:test";
import { AccountLedger } from "../src/ledger.ts";

test("deposit then withdraw updates balance", () => {
  const ledger = new AccountLedger();
  ledger.createAccount("a");
  ledger.deposit("a", 1000);
  ledger.withdraw("a", 400);
  assert.equal(ledger.getBalance("a"), 600);
  assert.equal(ledger.getTransactions("a").length, 2);
});

test("transfer moves funds", () => {
  const ledger = new AccountLedger();
  ledger.createAccount("a");
  ledger.createAccount("b");
  ledger.deposit("a", 500);
  ledger.transfer("a", "b", 200);
  assert.equal(ledger.getBalance("a"), 300);
  assert.equal(ledger.getBalance("b"), 200);
});

test("insufficient funds is an error", () => {
  const ledger = new AccountLedger();
  ledger.createAccount("a");
  ledger.deposit("a", 50);
  assert.throws(() => ledger.withdraw("a", 51));
  assert.equal(ledger.getBalance("a"), 50);
});
