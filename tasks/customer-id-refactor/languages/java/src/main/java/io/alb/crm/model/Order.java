package io.alb.crm.model;

public final class Order {
    private final String customerId;
    private final String sku;
    private final long cents;

    public Order(String customerId, String sku, long cents) {
        this.customerId = customerId;
        this.sku = sku;
        this.cents = cents;
    }

    public String customerId() {
        return customerId;
    }

    public String sku() { return sku; }

    public long cents() { return cents; }

}
