package io.alb.shop;

public final class Customer {
    private final String id;
    private final Loyalty loyalty;

    public Customer(String id, Loyalty loyalty) {
        this.id = id;
        this.loyalty = loyalty;
    }

    public String id() {
        return id;
    }

    public Loyalty loyalty() {
        return loyalty;
    }
}
