package io.alb.crm.json;

import io.alb.crm.model.Order;

public final class OrderCodec {
    public String write(Order order) {
        return "{\"customerId\":\"" + order.customerId() + "\",\"sku\":\"" + order.sku() + "\"}";
    }
}
