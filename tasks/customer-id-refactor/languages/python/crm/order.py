class Order:
    def __init__(self, customer_id: str, sku: str, cents: int) -> None:
        self.customer_id = customer_id
        self.sku = sku
        self.cents = cents
