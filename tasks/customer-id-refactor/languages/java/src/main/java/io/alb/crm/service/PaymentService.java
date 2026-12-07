package io.alb.crm.service;

import io.alb.crm.model.Payment;
import io.alb.crm.store.MemoryStores;

import java.util.ArrayList;
import java.util.List;

public final class PaymentService {
    private final List<Payment> payments = new ArrayList<>();
    private final MemoryStores stores;

    public PaymentService(MemoryStores stores) {
        this.stores = stores;
    }

    public void take(String id, long cents, String method) {
        stores.customer(id);
        payments.add(new Payment(id, cents, method));
    }
}
