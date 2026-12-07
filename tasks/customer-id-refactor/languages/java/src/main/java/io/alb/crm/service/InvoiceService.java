package io.alb.crm.service;

import io.alb.crm.model.Invoice;
import io.alb.crm.store.MemoryStores;

public final class InvoiceService {
    private final MemoryStores stores;

    public InvoiceService(MemoryStores stores) {
        this.stores = stores;
    }

    public void file(String id, long totalCents) {
        stores.customer(id);
        stores.addInvoice(new Invoice(id, totalCents));
    }
}
