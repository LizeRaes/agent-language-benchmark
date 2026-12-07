package io.alb.crm.model;

public final class SupportTicket {
    private final String customerId;
    private final String subject;

    public SupportTicket(String customerId, String subject) {
        this.customerId = customerId;
        this.subject = subject;
    }

    public String customerId() {
        return customerId;
    }

    public String subject() { return subject; }

}
