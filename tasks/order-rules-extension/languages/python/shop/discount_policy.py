from shop.loyalty import GOLD
from shop.payment_kind import GIFT_CARD

class DiscountPolicy:
    def gold_discount(self, subtotal, customer, payment) -> int:
        if customer.loyalty == GOLD:
            return subtotal // 10
        return 0

    def volume_discount(self, remaining, order) -> int:
        return 0

    def coupon_discount(self, remaining, order) -> int:
        return 0
