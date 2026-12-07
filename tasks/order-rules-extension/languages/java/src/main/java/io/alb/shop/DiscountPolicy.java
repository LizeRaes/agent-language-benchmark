package io.alb.shop;

public final class DiscountPolicy {
    public long goldDiscount(long subtotal, Customer customer, Payment payment) {
        if (customer.loyalty() == Loyalty.GOLD) {
            return subtotal / 10;
        }
        return 0;
    }

    public long volumeDiscount(long remaining, Order order) {
        return 0;
    }

    public long couponDiscount(long remaining, Order order) {
        return 0;
    }
}
