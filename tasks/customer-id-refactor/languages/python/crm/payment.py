class Payment:
    def __init__(self, customer_id: str, cents: int, method: str) -> None:
        self.customer_id = customer_id
        self.cents = cents
        self.method = method
