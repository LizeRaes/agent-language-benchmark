import unittest

from shop.address import Address
from shop.customer import Customer
from shop.line_item import LineItem
from shop.loyalty import GOLD, STANDARD
from shop.order import Order
from shop.payment import Payment
from shop.payment_kind import CARD
from shop.shop import Shop


def order(loyalty, kind, region, coupon, *lines):
    return Order(Customer("c1", loyalty), list(lines), Address(region), Payment(kind), coupon)


class VisiblePricingTest(unittest.TestCase):
    def setUp(self):
        self.shop = Shop()

    def test_california_card(self):
        result = self.shop.price(order(STANDARD, CARD, "US-CA", None, LineItem("a", 1, 10_000)))
        self.assertEqual(10_000, result.subtotal)
        self.assertEqual(0, result.discount)
        self.assertEqual(725, result.tax)
        self.assertEqual(10_725, result.total)

    def test_gold(self):
        result = self.shop.price(order(GOLD, CARD, "US-TX", None, LineItem("a", 1, 10_000)))
        self.assertEqual(1_000, result.discount)
        self.assertEqual(0, result.tax)
        self.assertEqual(9_000, result.total)

    def test_volume_and_coupon(self):
        result = self.shop.price(order(STANDARD, CARD, "US-TX", "SAVE10", LineItem("a", 10, 600)))
        self.assertEqual(1_300, result.discount)
        self.assertEqual(4_700, result.total)
