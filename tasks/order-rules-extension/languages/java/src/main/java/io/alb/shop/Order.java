package io.alb.shop;

import java.util.List;

public final class Order {
    private final Customer customer;
    private final List<LineItem> lines;
    private final Address shipTo;
    private final Payment payment;
    private final String coupon;

    public Order(Customer customer, List<LineItem> lines, Address shipTo, Payment payment, String coupon) {
        this.customer = customer;
        this.lines = List.copyOf(lines);
        this.shipTo = shipTo;
        this.payment = payment;
        this.coupon = coupon;
    }

    public Customer customer() {
        return customer;
    }

    public List<LineItem> lines() {
        return lines;
    }

    public Address shipTo() {
        return shipTo;
    }

    public Payment payment() {
        return payment;
    }

    public String coupon() {
        return coupon;
    }
}
