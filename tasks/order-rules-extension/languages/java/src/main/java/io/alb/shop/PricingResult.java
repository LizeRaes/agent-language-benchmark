package io.alb.shop;

public final class PricingResult {
    public final long subtotal;
    public final long discount;
    public final long tax;
    public final long total;

    public PricingResult(long subtotal, long discount, long tax, long total) {
        this.subtotal = subtotal;
        this.discount = discount;
        this.tax = tax;
        this.total = total;
    }
}
