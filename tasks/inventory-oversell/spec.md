# Inventory reservation

In-memory stock for SKU codes. Quantities are integers.

Public API:

- `stock(sku, qty)` — add units. `qty` must be `>= 1`. Unknown SKUs start at 0.
- `available(sku)` — units not yet reserved. Missing SKU is 0.
- `reserve(sku, qty)` — try to take `qty` units (`qty >= 1`). Returns true if and only if the SKU had at least `qty` available at the moment of the reservation. On success, available stock decreases by `qty`. On failure, stock is unchanged.
- `reserved(sku)` — units successfully reserved for that SKU since construction.

Concurrency: many reservations may run at the same time for one SKU. The number of successful `reserve` calls of size 1 against stock `N` must be exactly `N`. Available stock must never go negative.
