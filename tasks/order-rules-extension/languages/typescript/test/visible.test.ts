import assert from "node:assert/strict";
import test from "node:test";
import { Address } from "../src/address.ts";
import { Customer } from "../src/customer.ts";
import { LineItem } from "../src/line_item.ts";
import { Order } from "../src/order.ts";
import { Payment } from "../src/payment.ts";
import { Shop } from "../src/shop.ts";

function order(loyalty: "STANDARD" | "GOLD", kind: "CARD" | "GIFT_CARD", region: string, coupon: string | null, line: LineItem) {
  return new Order(new Customer("c1", loyalty), [line], new Address(region), new Payment(kind), coupon);
}

const shop = new Shop();

test("california card", () => {
  const result = shop.price(order("STANDARD", "CARD", "US-CA", null, new LineItem("a", 1, 10_000)));
  assert.equal(result.subtotal, 10_000);
  assert.equal(result.discount, 0);
  assert.equal(result.tax, 725);
  assert.equal(result.total, 10_725);
});

test("gold", () => {
  const result = shop.price(order("GOLD", "CARD", "US-TX", null, new LineItem("a", 1, 10_000)));
  assert.equal(result.discount, 1_000);
  assert.equal(result.tax, 0);
  assert.equal(result.total, 9_000);
});

test("volume and coupon", () => {
  const result = shop.price(order("STANDARD", "CARD", "US-TX", "SAVE10", new LineItem("a", 10, 600)));
  assert.equal(result.discount, 1_300);
  assert.equal(result.total, 4_700);
});
