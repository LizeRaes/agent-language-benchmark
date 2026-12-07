package io.alb.ledger;

public final class Transaction {
    public final String type;
    public final long amountCents;
    public final String counterparty;

    public Transaction(String type, long amountCents, String counterparty) {
        this.type = type;
        this.amountCents = amountCents;
        this.counterparty = counterparty;
    }
}
