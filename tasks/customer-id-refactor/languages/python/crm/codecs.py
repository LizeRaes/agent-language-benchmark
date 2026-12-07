from crm.customer import Customer
from crm.invoice import Invoice
from crm.order import Order


class CustomerCodec:
    def write(self, customer: Customer) -> str:
        return '{"customerId":"%s","name":"%s"}' % (customer.customer_id, customer.name)


class OrderCodec:
    def write(self, order: Order) -> str:
        return '{"customerId":"%s","sku":"%s"}' % (order.customer_id, order.sku)


class InvoiceCodec:
    def write(self, invoice: Invoice) -> str:
        return '{"customerId":"%s","totalCents":%d}' % (invoice.customer_id, invoice.totalCents)
