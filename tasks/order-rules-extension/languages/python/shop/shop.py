from shop.order_processor import OrderProcessor
from shop.order_store import OrderStore
from shop.pricing_engine import PricingEngine

class Shop:
    def __init__(self) -> None:
        self.engine = PricingEngine()
        self.processor = OrderProcessor(self.engine, OrderStore())

    def price(self, order):
        return self.engine.price(order)

    def checkout(self, order):
        return self.processor.process(order)
