import assert from "node:assert/strict";
import test from "node:test";
import { AccountLedger } from "../src/ledger.ts";

test("rejects duplicate and blank accounts", () => {
  const ledger = new AccountLedger();
  ledger.createAccount("a");
  assert.throws(() => ledger.createAccount("a"));
  assert.throws(() => ledger.createAccount(" "));
});

test("rejects non-positive amounts", () => {
  const ledger = new AccountLedger();
  ledger.createAccount("a");
  assert.throws(() => ledger.deposit("a", 0));
  assert.throws(() => ledger.withdraw("a", -1));
});

test("failed transfer does not credit destination", () => {
  const ledger = new AccountLedger();
  ledger.createAccount("a");
  ledger.createAccount("b");
  ledger.deposit("a", 10);
  assert.throws(() => ledger.transfer("a", "b", 11));
  assert.equal(ledger.getBalance("a"), 10);
  assert.equal(ledger.getBalance("b"), 0);
});

test("transfer history uses expected types", () => {
  const ledger = new AccountLedger();
  ledger.createAccount("a");
  ledger.createAccount("b");
  ledger.deposit("a", 100);
  ledger.transfer("a", "b", 40);
  assert.equal(ledger.getTransactions("a")[1].type, "TRANSFER_OUT");
  assert.equal(ledger.getTransactions("b")[0].type, "TRANSFER_IN");
});

test("unknown account is an error", () => {
  const ledger = new AccountLedger();
  assert.throws(() => ledger.getBalance("missing"));
});
