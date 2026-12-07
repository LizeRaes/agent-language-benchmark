import { DiscountPolicy } from "./discount_policy.ts";
import { Order } from "./order.ts";
import { PricingResult } from "./pricing_result.ts";
import { TaxPolicy } from "./tax_policy.ts";

export class PricingEngine {
  discounts = new DiscountPolicy();
  taxes = new TaxPolicy();
  price(order: Order): PricingResult {
    let subtotal = 0;
    for (const line of order.lines) subtotal += line.qty * line.unitCents;
    const gold = this.discounts.goldDiscount(subtotal, order.customer, order.payment);
    let remaining = subtotal - gold;
    const volume = this.discounts.volumeDiscount(remaining, order);
    remaining -= volume;
    const coupon = this.discounts.couponDiscount(remaining, order);
    remaining -= coupon;
    const discount = gold + volume + coupon;
    const tax = this.taxes.tax(remaining, order.shipTo, order.payment);
    return new PricingResult(subtotal, discount, tax, remaining + tax);
  }
}
