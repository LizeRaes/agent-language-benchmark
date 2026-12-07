import { Account } from "./account.ts";
import { AuditEvent } from "./audit_event.ts";
import { Customer } from "./customer.ts";
import { Invoice } from "./invoice.ts";
import { Note } from "./note.ts";
import { Notification } from "./notification.ts";
import { Order } from "./order.ts";
import { Payment } from "./payment.ts";
import { MemoryStores } from "./stores.ts";
import { SupportTicket } from "./support_ticket.ts";

export class CustomerService {
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  register(id: string, name: string): void {
    this.stores.putCustomer(new Customer(id, name));
  }
  get(id: string): Customer {
    return this.stores.customer(id);
  }
}

export class OrderService {
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  place(id: string, sku: string, cents: number): void {
    this.stores.customer(id);
    const list = this.stores.orders.get(id) ?? [];
    list.push(new Order(id, sku, cents));
    this.stores.orders.set(id, list);
  }
  list(id: string): Order[] {
    return this.stores.orders.get(id) ?? [];
  }
}

export class InvoiceService {
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  file(id: string, totalCents: number): void {
    this.stores.customer(id);
    const list = this.stores.invoices.get(id) ?? [];
    list.push(new Invoice(id, totalCents));
    this.stores.invoices.set(id, list);
  }
}

export class SupportService {
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  open(id: string, subject: string): void {
    this.stores.customer(id);
    const list = this.stores.tickets.get(id) ?? [];
    list.push(new SupportTicket(id, subject));
    this.stores.tickets.set(id, list);
  }
  list(id: string): SupportTicket[] {
    return this.stores.tickets.get(id) ?? [];
  }
}

export class LoyaltyService {
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  add(id: string, points: number): void {
    this.stores.customer(id);
    this.stores.loyalty.set(id, this.get(id) + points);
  }
  get(id: string): number {
    return this.stores.loyalty.get(id) ?? 0;
  }
}

export class SearchService {
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  byName(prefix: string): Customer[] {
    return [...this.stores.customers.values()].filter((c) => c.name.startsWith(prefix));
  }
}

export class AuditService {
  events: AuditEvent[] = [];
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  record(id: string, action: string): void {
    this.stores.customer(id);
    this.events.push(new AuditEvent(id, action));
  }
}

export class NotificationService {
  sent: Notification[] = [];
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  notify(id: string, message: string): void {
    this.stores.customer(id);
    this.sent.push(new Notification(id, message));
  }
}

export class NoteService {
  notes: Note[] = [];
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  add(id: string, body: string): void {
    this.stores.customer(id);
    this.notes.push(new Note(id, body));
  }
}

export class AccountService {
  accounts = new Map<string, Account>();
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  open(id: string): void {
    this.stores.customer(id);
    this.accounts.set(id, new Account(id, "OPEN"));
  }
}

export class PaymentService {
  payments: Payment[] = [];
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  take(id: string, cents: number, method: string): void {
    this.stores.customer(id);
    this.payments.push(new Payment(id, cents, method));
  }
}

export class ReportService {
    stores: MemoryStores;
  constructor(stores: MemoryStores) {
    this.stores = stores;
  }
  customerCount(): number {
    return this.stores.customers.size;
  }
}
