package io.alb.crm.model;

public final class Note {
    private final String customerId;
    private final String body;

    public Note(String customerId, String body) {
        this.customerId = customerId;
        this.body = body;
    }

    public String customerId() {
        return customerId;
    }

    public String body() { return body; }

}
