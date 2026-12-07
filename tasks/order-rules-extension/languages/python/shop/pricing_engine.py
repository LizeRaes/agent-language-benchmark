from shop.discount_policy import DiscountPolicy
from shop.pricing_result import PricingResult
from shop.tax_policy import TaxPolicy

class PricingEngine:
    def __init__(self) -> None:
        self.discounts = DiscountPolicy()
        self.taxes = TaxPolicy()

    def price(self, order):
        subtotal = sum(line.qty * line.unit_cents for line in order.lines)
        gold = self.discounts.gold_discount(subtotal, order.customer, order.payment)
        remaining = subtotal - gold
        volume = self.discounts.volume_discount(remaining, order)
        remaining -= volume
        coupon = self.discounts.coupon_discount(remaining, order)
        remaining -= coupon
        discount = gold + volume + coupon
        tax = self.taxes.tax(remaining, order.ship_to, order.payment)
        return PricingResult(subtotal, discount, tax, remaining + tax)
