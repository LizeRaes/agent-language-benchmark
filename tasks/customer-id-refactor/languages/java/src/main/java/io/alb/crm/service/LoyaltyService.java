package io.alb.crm.service;

import io.alb.crm.store.MemoryStores;

public final class LoyaltyService {
    private final MemoryStores stores;

    public LoyaltyService(MemoryStores stores) {
        this.stores = stores;
    }

    public void add(String id, int points) {
        stores.customer(id);
        stores.loyalty.put(id, get(id) + points);
    }

    public int get(String id) {
        return stores.loyalty.getOrDefault(id, 0);
    }
}
