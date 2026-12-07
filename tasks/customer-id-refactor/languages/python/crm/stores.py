from crm.account import Account
from crm.customer import Customer
from crm.invoice import Invoice
from crm.order import Order
from crm.support_ticket import SupportTicket


class MemoryStores:
    def __init__(self) -> None:
        self.customers: dict[str, Customer] = {}
        self.orders: dict[str, list[Order]] = {}
        self.invoices: dict[str, list[Invoice]] = {}
        self.tickets: dict[str, list[SupportTicket]] = {}
        self.loyalty: dict[str, int] = {}

    def put_customer(self, customer: Customer) -> None:
        self.customers[customer.customer_id] = customer

    def customer(self, id: str) -> Customer:
        if id not in self.customers:
            raise ValueError("unknown customer")
        return self.customers[id]
