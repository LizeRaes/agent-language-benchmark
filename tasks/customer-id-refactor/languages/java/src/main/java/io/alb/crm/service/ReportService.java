package io.alb.crm.service;

import io.alb.crm.store.MemoryStores;

public final class ReportService {
    private final MemoryStores stores;

    public ReportService(MemoryStores stores) {
        this.stores = stores;
    }

    public int customerCount() {
        return stores.customers.size();
    }
}
