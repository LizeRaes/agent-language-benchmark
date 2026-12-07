package io.alb.crm.model;

public final class AuditEvent {
    private final String customerId;
    private final String action;

    public AuditEvent(String customerId, String action) {
        this.customerId = customerId;
        this.action = action;
    }

    public String customerId() {
        return customerId;
    }

    public String action() { return action; }

}
