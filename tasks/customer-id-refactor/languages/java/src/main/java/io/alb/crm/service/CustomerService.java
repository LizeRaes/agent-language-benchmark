package io.alb.crm.service;

import io.alb.crm.model.Customer;
import io.alb.crm.store.MemoryStores;

public final class CustomerService {
    private final MemoryStores stores;

    public CustomerService(MemoryStores stores) {
        this.stores = stores;
    }

    public void register(String id, String name) {
        stores.putCustomer(new Customer(id, name));
    }

    public Customer get(String id) {
        return stores.customer(id);
    }
}
