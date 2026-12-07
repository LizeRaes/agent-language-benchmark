package io.alb.crm.service;

import io.alb.crm.model.AuditEvent;
import io.alb.crm.store.MemoryStores;

import java.util.ArrayList;
import java.util.List;

public final class AuditService {
    private final List<AuditEvent> events = new ArrayList<>();
    private final MemoryStores stores;

    public AuditService(MemoryStores stores) {
        this.stores = stores;
    }

    public void record(String id, String action) {
        stores.customer(id);
        events.add(new AuditEvent(id, action));
    }

    public List<AuditEvent> events() {
        return List.copyOf(events);
    }
}
