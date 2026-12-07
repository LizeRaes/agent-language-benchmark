import { Address } from "./address.ts";
import { Customer } from "./customer.ts";
import { LineItem } from "./line_item.ts";
import { Payment } from "./payment.ts";

export class Order {
    customer: Customer;
  lines: LineItem[];
  shipTo: Address;
  payment: Payment;
  coupon: string | null;
  constructor(customer: Customer, lines: LineItem[], shipTo: Address, payment: Payment, coupon: string | null) {
    this.customer = customer;
    this.lines = lines;
    this.shipTo = shipTo;
    this.payment = payment;
    this.coupon = coupon;
  }
}
