package io.alb.crm.service;

import io.alb.crm.model.Order;
import io.alb.crm.store.MemoryStores;

import java.util.List;

public final class OrderService {
    private final MemoryStores stores;

    public OrderService(MemoryStores stores) {
        this.stores = stores;
    }

    public void place(String id, String sku, long cents) {
        stores.customer(id);
        stores.addOrder(new Order(id, sku, cents));
    }

    public List<Order> list(String id) {
        return stores.orders.getOrDefault(id, List.of());
    }
}
