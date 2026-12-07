package io.alb.shop;

import java.util.ArrayList;
import java.util.List;

public final class OrderStore {
    private final List<Order> orders = new ArrayList<>();

    public void save(Order order) {
        orders.add(order);
    }

    public List<Order> all() {
        return List.copyOf(orders);
    }
}
