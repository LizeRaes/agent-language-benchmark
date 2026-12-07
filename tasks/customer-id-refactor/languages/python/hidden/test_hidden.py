import unittest

from crm.crm import Crm
from crm.customer_id import CustomerId


class HiddenCustomerIdTest(unittest.TestCase):
    def test_domain_holds_customer_id(self):
        ident = CustomerId.parse("CUS-00000042")
        crm = Crm()
        crm.register(ident, "Grace")
        crm.place_order(ident, "SKU", 199)
        crm.open_ticket(ident, "help")
        crm.add_loyalty(ident, 7)
        self.assertIsInstance(crm.customer(ident).customer_id, CustomerId)
        self.assertEqual(1, len(crm.orders(ident)))
        self.assertIsInstance(crm.orders(ident)[0].customer_id, CustomerId)
        self.assertEqual(1, len(crm.tickets(ident)))
        self.assertIsInstance(crm.tickets(ident)[0].customer_id, CustomerId)
        self.assertEqual(7, crm.loyalty(ident))
        self.assertEqual(1, len(crm.search_by_name("Gr")))
        self.assertEqual(ident, CustomerId.parse("CUS-00000042"))

    def test_more_invalid(self):
        for raw in ("CUS-0000000A", "CUS-000000001", "CUS00000001", " CUS-00000001"):
            with self.assertRaises(Exception):
                CustomerId.parse(raw)
