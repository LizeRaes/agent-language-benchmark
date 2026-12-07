import assert from "node:assert/strict";
import test from "node:test";
import { Crm } from "../src/crm.ts";
import { CustomerId } from "../src/customer_id.ts";

test("domain holds CustomerId", () => {
  const id = CustomerId.parse("CUS-00000042");
  const crm = new Crm();
  crm.register(id, "Grace");
  crm.placeOrder(id, "SKU", 199);
  crm.openTicket(id, "help");
  crm.addLoyalty(id, 7);
  assert.equal(crm.customer(id).customerId instanceof CustomerId, true);
  assert.equal(crm.orders(id).length, 1);
  assert.equal(crm.orders(id)[0].customerId instanceof CustomerId, true);
  assert.equal(crm.tickets(id).length, 1);
  assert.equal(crm.tickets(id)[0].customerId instanceof CustomerId, true);
  assert.equal(crm.loyalty(id), 7);
  assert.equal(crm.searchByName("Gr").length, 1);
  assert.equal(String(id), String(CustomerId.parse("CUS-00000042")));
});

test("more invalid", () => {
  for (const raw of ["CUS-0000000A", "CUS-000000001", "CUS00000001", " CUS-00000001"]) {
    assert.throws(() => CustomerId.parse(raw));
  }
});
