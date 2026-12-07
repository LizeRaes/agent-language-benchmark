from crm.codecs import CustomerCodec
from crm.services import (
    AuditService,
    CustomerService,
    InvoiceService,
    LoyaltyService,
    OrderService,
    SearchService,
    SupportService,
)
from crm.stores import MemoryStores


class Crm:
    def __init__(self) -> None:
        self.stores = MemoryStores()
        self.customers = CustomerService(self.stores)
        self.order_svc = OrderService(self.stores)
        self.invoices = InvoiceService(self.stores)
        self.support = SupportService(self.stores)
        self.loyalty_svc = LoyaltyService(self.stores)
        self.search = SearchService(self.stores)
        self.audit = AuditService(self.stores)
        self.codec = CustomerCodec()

    def register(self, id, name: str) -> None:
        self.customers.register(id, name)
        self.audit.record(id, "register")

    def customer(self, id):
        return self.customers.get(id)

    def place_order(self, id, sku: str, cents: int) -> None:
        self.order_svc.place(id, sku, cents)
        self.invoices.file(id, cents)

    def open_ticket(self, id, subject: str) -> None:
        self.support.open(id, subject)

    def add_loyalty(self, id, points: int) -> None:
        self.loyalty_svc.add(id, points)

    def loyalty(self, id) -> int:
        return self.loyalty_svc.get(id)

    def export_customer_json(self, id) -> str:
        return self.codec.write(self.customers.get(id))

    def tickets(self, id):
        return self.support.list(id)

    def orders(self, id):
        return self.order_svc.list(id)

    def search_by_name(self, prefix: str):
        return self.search.by_name(prefix)
