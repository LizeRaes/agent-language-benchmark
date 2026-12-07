class LineItem:
    def __init__(self, sku: str, qty: int, unit_cents: int) -> None:
        if qty < 1:
            raise ValueError("qty")
        self.sku = sku
        self.qty = qty
        self.unit_cents = unit_cents
