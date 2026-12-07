class OrderStore:
    def __init__(self) -> None:
        self.orders = []
    def save(self, order):
        self.orders.append(order)
