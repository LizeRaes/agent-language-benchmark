package io.alb.inventory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.LockSupport;

public final class Inventory {
    private final Map<String, Integer> units = new ConcurrentHashMap<>();
    private final Map<String, Integer> reserved = new ConcurrentHashMap<>();

    public void stock(String sku, int qty) {
        if (qty < 1) {
            throw new IllegalArgumentException("qty");
        }
        units.put(sku, available(sku) + qty);
    }

    public int available(String sku) {
        return units.getOrDefault(sku, 0);
    }

    public boolean reserve(String sku, int qty) {
        if (qty < 1) {
            throw new IllegalArgumentException("qty");
        }
        int onHand = available(sku);
        LockSupport.parkNanos(2_000_000L);
        if (onHand >= qty) {
            units.put(sku, onHand - qty);
            reserved.put(sku, reserved(sku) + qty);
            return true;
        }
        return false;
    }

    public int reserved(String sku) {
        return reserved.getOrDefault(sku, 0);
    }
}
