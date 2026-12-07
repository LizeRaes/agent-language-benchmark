class Order:
    def __init__(self, customer, lines, ship_to, payment, coupon) -> None:
        self.customer = customer
        self.lines = list(lines)
        self.ship_to = ship_to
        self.payment = payment
        self.coupon = coupon
