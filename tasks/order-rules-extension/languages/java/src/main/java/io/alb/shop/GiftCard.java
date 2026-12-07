package io.alb.shop;

public final class GiftCard {
    private long balanceCents;

    public GiftCard(long balanceCents) {
        this.balanceCents = balanceCents;
    }

    public long balanceCents() {
        return balanceCents;
    }
}
