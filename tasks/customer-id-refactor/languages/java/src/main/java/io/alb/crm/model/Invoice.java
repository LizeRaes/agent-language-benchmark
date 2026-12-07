package io.alb.crm.model;

public final class Invoice {
    private final String customerId;
    private final long totalCents;

    public Invoice(String customerId, long totalCents) {
        this.customerId = customerId;
        this.totalCents = totalCents;
    }

    public String customerId() {
        return customerId;
    }

    public long totalCents() { return totalCents; }

}
