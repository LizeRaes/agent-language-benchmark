package io.alb.crm.model;

public final class Account {
    private final String customerId;
    private final String status;

    public Account(String customerId, String status) {
        this.customerId = customerId;
        this.status = status;
    }

    public String customerId() {
        return customerId;
    }

    public String status() { return status; }

}
