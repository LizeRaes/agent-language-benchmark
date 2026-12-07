package io.alb.crm.service;

import io.alb.crm.model.SupportTicket;
import io.alb.crm.store.MemoryStores;

import java.util.List;

public final class SupportService {
    private final MemoryStores stores;

    public SupportService(MemoryStores stores) {
        this.stores = stores;
    }

    public void open(String id, String subject) {
        stores.customer(id);
        stores.addTicket(new SupportTicket(id, subject));
    }

    public List<SupportTicket> list(String id) {
        return stores.tickets.getOrDefault(id, List.of());
    }
}
