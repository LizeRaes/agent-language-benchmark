package io.alb.shop;

public final class Payment {
    private final PaymentKind kind;

    public Payment(PaymentKind kind) {
        this.kind = kind;
    }

    public PaymentKind kind() {
        return kind;
    }
}
