package io.alb.crm.service;

import io.alb.crm.model.Notification;
import io.alb.crm.store.MemoryStores;

import java.util.ArrayList;
import java.util.List;

public final class NotificationService {
    private final List<Notification> sent = new ArrayList<>();
    private final MemoryStores stores;

    public NotificationService(MemoryStores stores) {
        this.stores = stores;
    }

    public void notify(String id, String message) {
        stores.customer(id);
        sent.add(new Notification(id, message));
    }

    public List<Notification> sent() {
        return List.copyOf(sent);
    }
}
