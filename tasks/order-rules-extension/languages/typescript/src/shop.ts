import { Order } from "./order.ts";
import { OrderProcessor } from "./order_processor.ts";
import { OrderStore } from "./order_store.ts";
import { PricingEngine } from "./pricing_engine.ts";

export class Shop {
  engine = new PricingEngine();
  processor = new OrderProcessor(this.engine, new OrderStore());
  price(order: Order) { return this.engine.price(order); }
  checkout(order: Order) { return this.processor.process(order); }
}
