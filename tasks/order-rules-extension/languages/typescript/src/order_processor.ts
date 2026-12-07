import { Invoice } from "./invoice.ts";
import { Order } from "./order.ts";
import { OrderStore } from "./order_store.ts";
import { PricingEngine } from "./pricing_engine.ts";

export class OrderProcessor {
    engine: PricingEngine;
  store: OrderStore;
  constructor(engine: PricingEngine, store: OrderStore) {
    this.engine = engine;
    this.store = store;
  }
  process(order: Order): Invoice {
    this.store.save(order);
    return new Invoice(this.engine.price(order));
  }
}
