from shop.invoice import Invoice

class OrderProcessor:
    def __init__(self, engine, store) -> None:
        self.engine = engine
        self.store = store

    def process(self, order):
        self.store.save(order)
        return Invoice(self.engine.price(order))
