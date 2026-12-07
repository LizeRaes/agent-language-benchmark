import { Customer } from "./customer.ts";
import { Invoice } from "./invoice.ts";
import { Order } from "./order.ts";

export class CustomerCodec {
  write(customer: Customer): string {
    return JSON.stringify({ customerId: customer.customerId, name: customer.name });
  }
}

export class OrderCodec {
  write(order: Order): string {
    return JSON.stringify({ customerId: order.customerId, sku: order.sku });
  }
}

export class InvoiceCodec {
  write(invoice: Invoice): string {
    return JSON.stringify({ customerId: invoice.customerId, totalCents: invoice.totalCents });
  }
}
