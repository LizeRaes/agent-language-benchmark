import unittest

from crm.crm import Crm
from crm.customer_id import CustomerId


class VisibleCustomerIdTest(unittest.TestCase):
    def test_register_and_export(self):
        ident = CustomerId.parse("CUS-00000001")
        crm = Crm()
        crm.register(ident, "Ada")
        self.assertEqual("Ada", crm.customer(ident).name)
        self.assertEqual("CUS-00000001", str(crm.customer(ident).customer_id))
        json = crm.export_customer_json(ident)
        self.assertIn("CUS-00000001", json)
        self.assertIn("Ada", json)

    def test_rejects_invalid(self):
        with self.assertRaises(Exception):
            CustomerId.parse("cus-00000001")
        with self.assertRaises(Exception):
            CustomerId.parse("CUS-1")
        with self.assertRaises(Exception):
            CustomerId.parse("")
