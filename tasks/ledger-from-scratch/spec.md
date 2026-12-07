# Ledger specification

Implement an in-memory account ledger.

## API

- `createAccount(accountId)`
  - Creates a new account with balance `0`.
  - Duplicate IDs are an error.
  - Empty or blank IDs are an error.
- `deposit(accountId, amountCents)`
  - Credits a positive amount.
  - Unknown accounts are an error.
  - Zero or negative amounts are an error.
- `withdraw(accountId, amountCents)`
  - Debits a positive amount if funds are sufficient.
  - Unknown accounts, non-positive amounts, and insufficient funds are errors.
- `transfer(fromAccountId, toAccountId, amountCents)`
  - Moves a positive amount between two different accounts.
  - Must not credit the destination if the source cannot pay.
  - Same-account transfers are an error.
- `getBalance(accountId)`
  - Returns the current balance in cents.
- `getTransactions(accountId)`
  - Returns the account's history in chronological order.
  - Each transaction has `type`, `amountCents`, and optional `counterparty`.
  - Types: `DEPOSIT`, `WITHDRAW`, `TRANSFER_IN`, `TRANSFER_OUT`.

## Language mapping

- Java: `io.alb.ledger.AccountLedger` and `io.alb.ledger.Transaction`
- Python: `ledger.account_ledger.AccountLedger` and `ledger.account_ledger.Transaction`
- TypeScript: `src/ledger.ts` exporting `AccountLedger` and `Transaction`

Use language-idiomatic errors, but keep the behaviour above equivalent.
