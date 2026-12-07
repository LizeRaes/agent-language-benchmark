class PricingResult:
    def __init__(self, subtotal: int, discount: int, tax: int, total: int) -> None:
        self.subtotal = subtotal
        self.discount = discount
        self.tax = tax
        self.total = total
