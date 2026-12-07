package io.alb.crm;

import io.alb.crm.json.CustomerCodec;
import io.alb.crm.model.Customer;
import io.alb.crm.model.Order;
import io.alb.crm.model.SupportTicket;
import io.alb.crm.service.AuditService;
import io.alb.crm.service.CustomerService;
import io.alb.crm.service.InvoiceService;
import io.alb.crm.service.LoyaltyService;
import io.alb.crm.service.OrderService;
import io.alb.crm.service.SearchService;
import io.alb.crm.service.SupportService;
import io.alb.crm.store.MemoryStores;

import java.util.List;

public final class Crm {
    private final MemoryStores stores = new MemoryStores();
    private final CustomerService customers = new CustomerService(stores);
    private final OrderService orders = new OrderService(stores);
    private final InvoiceService invoices = new InvoiceService(stores);
    private final SupportService support = new SupportService(stores);
    private final LoyaltyService loyalty = new LoyaltyService(stores);
    private final SearchService search = new SearchService(stores);
    private final AuditService audit = new AuditService(stores);
    private final CustomerCodec codec = new CustomerCodec();

    public void register(String id, String name) {
        customers.register(id, name);
        audit.record(id, "register");
    }

    public Customer customer(String id) {
        return customers.get(id);
    }

    public void placeOrder(String id, String sku, long cents) {
        orders.place(id, sku, cents);
        invoices.file(id, cents);
    }

    public void openTicket(String id, String subject) {
        support.open(id, subject);
    }

    public void addLoyalty(String id, int points) {
        loyalty.add(id, points);
    }

    public int loyalty(String id) {
        return loyalty.get(id);
    }

    public String exportCustomerJson(String id) {
        return codec.write(customers.get(id));
    }

    public List<SupportTicket> tickets(String id) {
        return support.list(id);
    }

    public List<Order> orders(String id) {
        return orders.list(id);
    }

    public List<Customer> searchByName(String prefix) {
        return search.byName(prefix);
    }
}
