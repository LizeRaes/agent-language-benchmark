package io.alb.shop;

import java.util.HashMap;
import java.util.Map;

public final class Catalog {
    private final Map<String, Long> prices = new HashMap<>();

    public void put(String sku, long unitCents) {
        prices.put(sku, unitCents);
    }

    public long price(String sku) {
        return prices.getOrDefault(sku, 0L);
    }
}
