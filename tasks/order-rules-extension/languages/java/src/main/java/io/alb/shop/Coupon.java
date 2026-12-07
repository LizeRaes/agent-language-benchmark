package io.alb.shop;

public final class Coupon {
    private final String code;

    public Coupon(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
