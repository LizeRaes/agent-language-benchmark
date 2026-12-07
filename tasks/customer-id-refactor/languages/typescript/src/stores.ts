import { Customer } from "./customer.ts";
import { Invoice } from "./invoice.ts";
import { Order } from "./order.ts";
import { SupportTicket } from "./support_ticket.ts";

export class MemoryStores {
  customers = new Map<string, Customer>();
  orders = new Map<string, Order[]>();
  invoices = new Map<string, Invoice[]>();
  tickets = new Map<string, SupportTicket[]>();
  loyalty = new Map<string, number>();

  putCustomer(customer: Customer): void {
    this.customers.set(customer.customerId, customer);
  }

  customer(id: string): Customer {
    const found = this.customers.get(id);
    if (!found) throw new Error("unknown customer");
    return found;
  }
}
