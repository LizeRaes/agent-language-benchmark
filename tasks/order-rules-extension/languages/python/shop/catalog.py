class Catalog:
    def __init__(self) -> None:
        self.prices = {}
    def put(self, sku, unit_cents):
        self.prices[sku] = unit_cents
