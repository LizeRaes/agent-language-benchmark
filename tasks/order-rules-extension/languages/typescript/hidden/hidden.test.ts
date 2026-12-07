import assert from "node:assert/strict";
import test from "node:test";
import { Address } from "../src/address.ts";
import { Customer } from "../src/customer.ts";
import { LineItem } from "../src/line_item.ts";
import { Order } from "../src/order.ts";
import { Payment } from "../src/payment.ts";
import { PricingEngine } from "../src/pricing_engine.ts";

test("gift card exempts tax and gold", () => {
  const result = new PricingEngine().price(new Order(
    new Customer("c", "GOLD"),
    [new LineItem("a", 1, 10_000)],
    new Address("US-CA"),
    new Payment("GIFT_CARD"),
    "SAVE10"
  ));
  assert.equal(result.discount, 0);
  assert.equal(result.tax, 0);
  assert.equal(result.total, 10_000);
});

test("new york tax", () => {
  const result = new PricingEngine().price(new Order(
    new Customer("c", "STANDARD"),
    [new LineItem("a", 1, 10_000)],
    new Address("US-NY"),
    new Payment("CARD"),
    null
  ));
  assert.equal(result.tax, 875);
  assert.equal(result.total, 10_875);
});
