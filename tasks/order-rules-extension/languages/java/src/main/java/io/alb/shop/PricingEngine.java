package io.alb.shop;

public final class PricingEngine {
    private final DiscountPolicy discounts = new DiscountPolicy();
    private final TaxPolicy taxes = new TaxPolicy();

    public PricingResult price(Order order) {
        long subtotal = 0;
        for (LineItem line : order.lines()) {
            subtotal += (long) line.qty() * line.unitCents();
        }
        long gold = discounts.goldDiscount(subtotal, order.customer(), order.payment());
        long remaining = subtotal - gold;
        long volume = discounts.volumeDiscount(remaining, order);
        remaining -= volume;
        long coupon = discounts.couponDiscount(remaining, order);
        remaining -= coupon;
        long discount = gold + volume + coupon;
        long tax = taxes.tax(remaining, order.shipTo(), order.payment());
        return new PricingResult(subtotal, discount, tax, remaining + tax);
    }
}
