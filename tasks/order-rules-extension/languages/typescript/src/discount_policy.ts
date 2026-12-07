import { Order } from "./order.ts";

export class DiscountPolicy {
  goldDiscount(subtotal: number, customer: { loyalty: string }, _payment: { kind: string }): number {
    return customer.loyalty === "GOLD" ? Math.trunc(subtotal / 10) : 0;
  }
  volumeDiscount(_remaining: number, _order: Order): number {
    return 0;
  }
  couponDiscount(_remaining: number, _order: Order): number {
    return 0;
  }
}
