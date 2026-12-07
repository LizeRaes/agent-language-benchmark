package io.alb.shop;

public final class OrderProcessor {
    private final PricingEngine engine;
    private final OrderStore store;

    public OrderProcessor(PricingEngine engine, OrderStore store) {
        this.engine = engine;
        this.store = store;
    }

    public Invoice process(Order order) {
        store.save(order);
        return new Invoice(engine.price(order));
    }
}
