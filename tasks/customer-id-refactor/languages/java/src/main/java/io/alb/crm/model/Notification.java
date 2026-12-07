package io.alb.crm.model;

public final class Notification {
    private final String customerId;
    private final String message;

    public Notification(String customerId, String message) {
        this.customerId = customerId;
        this.message = message;
    }

    public String customerId() {
        return customerId;
    }

    public String message() { return message; }

}
