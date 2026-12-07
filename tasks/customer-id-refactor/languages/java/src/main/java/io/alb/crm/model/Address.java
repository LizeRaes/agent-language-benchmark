package io.alb.crm.model;

public final class Address {
    private final String city;

    public Address(String city) {
        this.city = city;
    }

    public String city() {
        return city;
    }
}
