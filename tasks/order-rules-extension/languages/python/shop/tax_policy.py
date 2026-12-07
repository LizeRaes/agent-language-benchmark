class TaxPolicy:
    def tax(self, taxable, ship_to, payment) -> int:
        return taxable * 8 // 100
