package io.alb.crm.model;

public final class LoyaltyAccount {
    private final String customerId;
    private final int points;

    public LoyaltyAccount(String customerId, int points) {
        this.customerId = customerId;
        this.points = points;
    }

    public String customerId() {
        return customerId;
    }

    public int points() { return points; }

}
