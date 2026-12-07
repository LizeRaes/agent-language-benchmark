package io.alb.shop;

public final class Address {
    private final String region;

    public Address(String region) {
        this.region = region;
    }

    public String region() {
        return region;
    }
}
