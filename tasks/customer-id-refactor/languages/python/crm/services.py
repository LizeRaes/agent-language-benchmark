from crm.audit_event import AuditEvent
from crm.customer import Customer
from crm.invoice import Invoice
from crm.note import Note
from crm.notification import Notification
from crm.order import Order
from crm.payment import Payment
from crm.stores import MemoryStores
from crm.support_ticket import SupportTicket
from crm.account import Account


class CustomerService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores

    def register(self, id: str, name: str) -> None:
        from crm.customer import Customer
        self.stores.put_customer(Customer(id, name))

    def get(self, id: str) -> Customer:
        return self.stores.customer(id)


class OrderService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores

    def place(self, id: str, sku: str, cents: int) -> None:
        self.stores.customer(id)
        self.stores.orders.setdefault(id, []).append(Order(id, sku, cents))

    def list(self, id: str) -> list[Order]:
        return list(self.stores.orders.get(id, []))


class InvoiceService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores

    def file(self, id: str, total_cents: int) -> None:
        self.stores.customer(id)
        self.stores.invoices.setdefault(id, []).append(Invoice(id, total_cents))


class SupportService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores

    def open(self, id: str, subject: str) -> None:
        self.stores.customer(id)
        self.stores.tickets.setdefault(id, []).append(SupportTicket(id, subject))

    def list(self, id: str) -> list[SupportTicket]:
        return list(self.stores.tickets.get(id, []))


class LoyaltyService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores

    def add(self, id: str, points: int) -> None:
        self.stores.customer(id)
        self.stores.loyalty[id] = self.get(id) + points

    def get(self, id: str) -> int:
        return self.stores.loyalty.get(id, 0)


class SearchService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores

    def by_name(self, prefix: str) -> list[Customer]:
        return [c for c in self.stores.customers.values() if c.name.startswith(prefix)]


class AuditService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores
        self.events: list[AuditEvent] = []

    def record(self, id: str, action: str) -> None:
        self.stores.customer(id)
        self.events.append(AuditEvent(id, action))


class NotificationService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores
        self.sent: list[Notification] = []

    def notify(self, id: str, message: str) -> None:
        self.stores.customer(id)
        self.sent.append(Notification(id, message))


class NoteService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores
        self.notes: list[Note] = []

    def add(self, id: str, body: str) -> None:
        self.stores.customer(id)
        self.notes.append(Note(id, body))


class AccountService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores
        self.accounts: dict[str, Account] = {}

    def open(self, id: str) -> None:
        self.stores.customer(id)
        self.accounts[id] = Account(id, "OPEN")


class PaymentService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores
        self.payments: list[Payment] = []

    def take(self, id: str, cents: int, method: str) -> None:
        self.stores.customer(id)
        self.payments.append(Payment(id, cents, method))


class ReportService:
    def __init__(self, stores: MemoryStores) -> None:
        self.stores = stores

    def customer_count(self) -> int:
        return len(self.stores.customers)
