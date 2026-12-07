package io.alb.shop;

public final class Shop {
    private final PricingEngine engine = new PricingEngine();
    private final OrderProcessor processor = new OrderProcessor(engine, new OrderStore());

    public PricingResult price(Order order) {
        return engine.price(order);
    }

    public Invoice checkout(Order order) {
        return processor.process(order);
    }
}
