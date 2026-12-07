package io.alb.shop;

public final class Invoice {
    private final PricingResult pricing;

    public Invoice(PricingResult pricing) {
        this.pricing = pricing;
    }

    public PricingResult pricing() {
        return pricing;
    }
}
