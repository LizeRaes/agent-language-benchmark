package io.alb.shop;

public final class TaxPolicy {
    public long tax(long taxable, Address shipTo, Payment payment) {
        return taxable * 8 / 100;
    }
}
