# Order pricing

All money is integer cents. Division truncates toward zero.

`PricingEngine.price(order)` returns a result with `subtotal`, `discount`, `tax`, and `total`.

Compute in this order:

1. `subtotal` = sum over lines of `qty * unitCents`. `qty` is `>= 1`.
2. Gold discount: if loyalty is `GOLD` **and** payment kind is not `GIFT_CARD`, subtract `subtotal / 10`.
3. Volume discount: if total units across lines `>= 10`, subtract 5% of the amount remaining after gold (`remaining / 20`).
4. Coupon: if `coupon` is `SAVE10` **and** the amount remaining after volume `>= 5000` **and** payment is not `GIFT_CARD`, subtract `1000`.
5. `discount` is the sum of the three discounts actually applied.
6. `taxable` = `subtotal - discount`.
7. Tax on `taxable`:
   - shipping region `US-CA`: `taxable * 725 / 10000`
   - shipping region `US-NY`: `taxable * 875 / 10000`
   - any other region: `0`
   - payment kind `GIFT_CARD`: tax is `0` regardless of region
8. `total` = `taxable + tax`

Existing gold-only 8% flat tax is incorrect under this spec.
