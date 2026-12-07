class Invoice:
    def __init__(self, customer_id: str, totalCents: int) -> None:
        self.customer_id = customer_id
        self.totalCents = totalCents
