package io.alb.crm.service;

import io.alb.crm.model.Account;
import io.alb.crm.store.MemoryStores;

import java.util.HashMap;
import java.util.Map;

public final class AccountService {
    private final Map<String, Account> accounts = new HashMap<>();
    private final MemoryStores stores;

    public AccountService(MemoryStores stores) {
        this.stores = stores;
    }

    public void open(String id) {
        stores.customer(id);
        accounts.put(id, new Account(id, "OPEN"));
    }

    public Account get(String id) {
        return accounts.get(id);
    }
}
