# Customer identifier

Canonical form: `CUS-` followed by exactly eight digits, for example `CUS-00000001`. Parsing is case-sensitive. No leading or trailing space.

`CustomerId.parse(raw)` (Python: `CustomerId.parse`, TypeScript: `CustomerId.parse`) rejects invalid values. Two ids with the same canonical string are equal and hash equal. `toString` / `str` / `toString()` is the canonical value.

Domain objects (`Customer`, `Account`, `Order`, `Invoice`, `Payment`, `SupportTicket`, `LoyaltyAccount`, `Notification`, `AuditEvent`, `Note`) must store a `CustomerId`, not a primitive string.

The `Crm` facade must accept `CustomerId` for every customer-keyed operation:

- `register(id, name)`
- `customer(id)`
- `placeOrder(id, sku, cents)`
- `openTicket(id, subject)`
- `addLoyalty(id, points)`
- `loyalty(id)`
- `exportCustomerJson(id)` — JSON object with `"customerId"` set to the canonical string, plus `"name"`
- `tickets(id)`
- `orders(id)`

`searchByName(prefix)` still takes a name prefix string and returns customers.

Invalid ids never enter stores. JSON codecs write the canonical string and, when reading, parse through `CustomerId`.
