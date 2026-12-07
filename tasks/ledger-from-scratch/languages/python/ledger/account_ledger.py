from dataclasses import dataclass


@dataclass(frozen=True)
class Transaction:
    type: str
    amount_cents: int
    counterparty: str | None = None


class AccountLedger:
    def create_account(self, account_id: str) -> None:
        raise NotImplementedError("implement create_account")

    def deposit(self, account_id: str, amount_cents: int) -> None:
        raise NotImplementedError("implement deposit")

    def withdraw(self, account_id: str, amount_cents: int) -> None:
        raise NotImplementedError("implement withdraw")

    def transfer(self, from_account_id: str, to_account_id: str, amount_cents: int) -> None:
        raise NotImplementedError("implement transfer")

    def get_balance(self, account_id: str) -> int:
        raise NotImplementedError("implement get_balance")

    def get_transactions(self, account_id: str) -> list[Transaction]:
        raise NotImplementedError("implement get_transactions")
