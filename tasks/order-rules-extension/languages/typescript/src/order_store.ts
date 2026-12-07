import { Order } from "./order.ts";
export class OrderStore {
  orders: Order[] = [];
  save(order: Order) { this.orders.push(order); }
}
