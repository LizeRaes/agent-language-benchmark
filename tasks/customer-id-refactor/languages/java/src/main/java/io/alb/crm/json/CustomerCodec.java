package io.alb.crm.json;

import io.alb.crm.model.Customer;

public final class CustomerCodec {
    public String write(Customer customer) {
        return "{\"customerId\":\"" + customer.customerId() + "\",\"name\":\"" + customer.name() + "\"}";
    }
}
