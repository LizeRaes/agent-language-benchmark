from dataclasses import dataclass


@dataclass(frozen=True)
class Transaction:
    type: str
    amount_cents: int
    counterparty: str | None = None


class AccountLedger:
    def __init__(self):
        self._balances = {}
        self._history = {}

    def create_account(self, account_id: str) -> None:
        if not account_id or not account_id.strip():
            raise ValueError("blank")
        if account_id in self._balances:
            raise ValueError("duplicate")
        self._balances[account_id] = 0
        self._history[account_id] = []

    def deposit(self, account_id: str, amount_cents: int) -> None:
        self._require(account_id)
        if amount_cents <= 0:
            raise ValueError("amount")
        self._balances[account_id] += amount_cents
        self._history[account_id].append(Transaction("DEPOSIT", amount_cents, None))

    def withdraw(self, account_id: str, amount_cents: int) -> None:
        self._require(account_id)
        if amount_cents <= 0:
            raise ValueError("amount")
        if self._balances[account_id] < amount_cents:
            raise ValueError("funds")
        self._balances[account_id] -= amount_cents
        self._history[account_id].append(Transaction("WITHDRAW", amount_cents, None))

    def transfer(self, from_account_id: str, to_account_id: str, amount_cents: int) -> None:
        if from_account_id == to_account_id:
            raise ValueError("same")
        self._require(from_account_id)
        self._require(to_account_id)
        if amount_cents <= 0:
            raise ValueError("amount")
        if self._balances[from_account_id] < amount_cents:
            raise ValueError("funds")
        self._balances[from_account_id] -= amount_cents
        self._balances[to_account_id] += amount_cents
        self._history[from_account_id].append(Transaction("TRANSFER_OUT", amount_cents, to_account_id))
        self._history[to_account_id].append(Transaction("TRANSFER_IN", amount_cents, from_account_id))

    def get_balance(self, account_id: str) -> int:
        self._require(account_id)
        return self._balances[account_id]

    def get_transactions(self, account_id: str) -> list[Transaction]:
        self._require(account_id)
        return list(self._history[account_id])

    def _require(self, account_id: str) -> None:
        if account_id not in self._balances:
            raise ValueError("missing")
