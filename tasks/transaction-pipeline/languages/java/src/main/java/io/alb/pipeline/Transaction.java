package io.alb.pipeline;

public final class Transaction {
    public final String accountId;
    public final long amountCents;
    public final String type;

    public Transaction(String accountId, long amountCents, String type) {
        this.accountId = accountId;
        this.amountCents = amountCents;
        this.type = type;
    }
}
