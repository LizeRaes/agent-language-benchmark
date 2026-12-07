package io.alb.crm.model;

public final class Customer {
    private final String customerId;
    private final String name;

    public Customer(String customerId, String name) {
        this.customerId = customerId;
        this.name = name;
    }

    public String customerId() {
        return customerId;
    }

    public String name() { return name; }

}
