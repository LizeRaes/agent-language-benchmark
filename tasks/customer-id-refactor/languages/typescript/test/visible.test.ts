import assert from "node:assert/strict";
import test from "node:test";
import { Crm } from "../src/crm.ts";
import { CustomerId } from "../src/customer_id.ts";

test("register and export", () => {
  const id = CustomerId.parse("CUS-00000001");
  const crm = new Crm();
  crm.register(id, "Ada");
  assert.equal(crm.customer(id).name, "Ada");
  assert.equal(String(crm.customer(id).customerId), "CUS-00000001");
  const json = crm.exportCustomerJson(id);
  assert.equal(json.includes("CUS-00000001"), true);
});

test("rejects invalid", () => {
  assert.throws(() => CustomerId.parse("cus-00000001"));
  assert.throws(() => CustomerId.parse("CUS-1"));
  assert.throws(() => CustomerId.parse(""));
});
