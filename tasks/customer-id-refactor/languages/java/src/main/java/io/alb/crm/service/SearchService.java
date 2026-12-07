package io.alb.crm.service;

import io.alb.crm.model.Customer;
import io.alb.crm.store.MemoryStores;

import java.util.ArrayList;
import java.util.List;

public final class SearchService {
    private final MemoryStores stores;

    public SearchService(MemoryStores stores) {
        this.stores = stores;
    }

    public List<Customer> byName(String prefix) {
        List<Customer> matches = new ArrayList<>();
        for (Customer customer : stores.customers.values()) {
            if (customer.name().startsWith(prefix)) {
                matches.add(customer);
            }
        }
        return matches;
    }
}
