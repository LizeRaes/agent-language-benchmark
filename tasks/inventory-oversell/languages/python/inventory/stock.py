import time

class Inventory:
    def __init__(self) -> None:
        self._stock: dict[str, int] = {}
        self._reserved: dict[str, int] = {}

    def stock(self, sku: str, qty: int) -> None:
        if qty < 1:
            raise ValueError("qty")
        self._stock[sku] = self.available(sku) + qty

    def available(self, sku: str) -> int:
        return self._stock.get(sku, 0)

    def reserve(self, sku: str, qty: int) -> bool:
        if qty < 1:
            raise ValueError("qty")
        available = self.available(sku)
        time.sleep(0.002)
        if available >= qty:
            self._stock[sku] = available - qty
            self._reserved[sku] = self.reserved(sku) + qty
            return True
        return False

    def reserved(self, sku: str) -> int:
        return self._reserved.get(sku, 0)
