import { CustomerCodec } from "./codecs.ts";
import {
  AuditService,
  CustomerService,
  InvoiceService,
  LoyaltyService,
  OrderService,
  SearchService,
  SupportService
} from "./services.ts";
import { MemoryStores } from "./stores.ts";

export class Crm {
  private stores = new MemoryStores();
  private customers = new CustomerService(this.stores);
  private orderSvc = new OrderService(this.stores);
  private invoices = new InvoiceService(this.stores);
  private support = new SupportService(this.stores);
  private loyaltySvc = new LoyaltyService(this.stores);
  private search = new SearchService(this.stores);
  private audit = new AuditService(this.stores);
  private codec = new CustomerCodec();

  register(id: string, name: string): void {
    this.customers.register(id, name);
    this.audit.record(id, "register");
  }

  customer(id: string) {
    return this.customers.get(id);
  }

  placeOrder(id: string, sku: string, cents: number): void {
    this.orderSvc.place(id, sku, cents);
    this.invoices.file(id, cents);
  }

  openTicket(id: string, subject: string): void {
    this.support.open(id, subject);
  }

  addLoyalty(id: string, points: number): void {
    this.loyaltySvc.add(id, points);
  }

  loyalty(id: string): number {
    return this.loyaltySvc.get(id);
  }

  exportCustomerJson(id: string): string {
    return this.codec.write(this.customers.get(id));
  }

  tickets(id: string) {
    return this.support.list(id);
  }

  orders(id: string) {
    return this.orderSvc.list(id);
  }

  searchByName(prefix: string) {
    return this.search.byName(prefix);
  }
}
