package io.alb.crm.model;

public final class Payment {
    private final String customerId;
    private final long cents;
    private final String method;

    public Payment(String customerId, long cents, String method) {
        this.customerId = customerId;
        this.cents = cents;
        this.method = method;
    }

    public String customerId() {
        return customerId;
    }

    public long cents() { return cents; }

    public String method() { return method; }

}
