import unittest

from shop.address import Address
from shop.customer import Customer
from shop.line_item import LineItem
from shop.loyalty import GOLD, STANDARD
from shop.order import Order
from shop.payment import Payment
from shop.payment_kind import CARD, GIFT_CARD
from shop.pricing_engine import PricingEngine


class HiddenPricingTest(unittest.TestCase):
    def test_gift_card(self):
        result = PricingEngine().price(Order(
            Customer("c", GOLD),
            [LineItem("a", 1, 10_000)],
            Address("US-CA"),
            Payment(GIFT_CARD),
            "SAVE10",
        ))
        self.assertEqual(0, result.discount)
        self.assertEqual(0, result.tax)
        self.assertEqual(10_000, result.total)

    def test_ny_tax(self):
        result = PricingEngine().price(Order(
            Customer("c", STANDARD),
            [LineItem("a", 1, 10_000)],
            Address("US-NY"),
            Payment(CARD),
            None,
        ))
        self.assertEqual(875, result.tax)
        self.assertEqual(10_875, result.total)
