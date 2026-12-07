package io.alb.crm.store;

import io.alb.crm.model.Customer;
import io.alb.crm.model.Invoice;
import io.alb.crm.model.Order;
import io.alb.crm.model.SupportTicket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MemoryStores {
    public final Map<String, Customer> customers = new HashMap<>();
    public final Map<String, List<Order>> orders = new HashMap<>();
    public final Map<String, List<Invoice>> invoices = new HashMap<>();
    public final Map<String, List<SupportTicket>> tickets = new HashMap<>();
    public final Map<String, Integer> loyalty = new HashMap<>();

    public void putCustomer(Customer customer) {
        customers.put(customer.customerId(), customer);
    }

    public Customer customer(String id) {
        Customer customer = customers.get(id);
        if (customer == null) {
            throw new IllegalArgumentException("unknown customer");
        }
        return customer;
    }

    public void addOrder(Order order) {
        orders.computeIfAbsent(order.customerId(), key -> new ArrayList<>()).add(order);
    }

    public void addInvoice(Invoice invoice) {
        invoices.computeIfAbsent(invoice.customerId(), key -> new ArrayList<>()).add(invoice);
    }

    public void addTicket(SupportTicket ticket) {
        tickets.computeIfAbsent(ticket.customerId(), key -> new ArrayList<>()).add(ticket);
    }
}
