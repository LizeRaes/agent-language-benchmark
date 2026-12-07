package io.alb.crm.json;

import io.alb.crm.model.Invoice;

public final class InvoiceCodec {
    public String write(Invoice invoice) {
        return "{\"customerId\":\"" + invoice.customerId() + "\",\"totalCents\":" + invoice.totalCents() + "}";
    }
}
