# Parallel transaction processing

Summarize a list of transactions by account. Output must be **deterministic**.

## API

- `summarize(transactions) -> summaries`
  - One `AccountSummary` per distinct valid-or-invalid account id that appears.
  - Sort summaries by `accountId` ascending (UTF-8 / UTF-16 lexicographic order of the raw string).

## Transaction

- `accountId` — string
- `amountCents` — integer
- `type` — `DEPOSIT` or `WITHDRAW`

## Validation

A transaction is **rejected** when any of:

- `accountId` is null, empty, or only whitespace
- `amountCents` is not a positive integer (`<= 0`)
- `type` is not exactly `DEPOSIT` or `WITHDRAW`

Rejected rows do not change `netCents`. They still count toward `rejectedCount` for that account id (use the raw `accountId` even if blank — blank and whitespace-only ids are grouped under the empty string `""`).

## Posted amounts

- `DEPOSIT` adds `amountCents` to `netCents`
- `WITHDRAW` subtracts `amountCents` from `netCents` (overdraft is allowed)
- `postedCount` is the number of valid transactions for the account

## AccountSummary

- `accountId`
- `netCents`
- `postedCount`
- `rejectedCount`

Empty input returns an empty list. Duplicate account ids merge into one summary.

## Language mapping

- Java: `io.alb.pipeline.TransactionPipeline`, `io.alb.pipeline.Transaction`, `io.alb.pipeline.AccountSummary`
- Python: `pipeline.transaction_pipeline.TransactionPipeline`, `pipeline.models.Transaction`, `pipeline.models.AccountSummary`
  - Methods: `summarize(transactions)`
  - Fields: `account_id`, `amount_cents`, `type`, `net_cents`, `posted_count`, `rejected_count`
- TypeScript: `src/pipeline.ts` exporting `TransactionPipeline`, `Transaction`, `AccountSummary`
