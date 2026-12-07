from dataclasses import dataclass


@dataclass(frozen=True)
class Transaction:
    account_id: str
    amount_cents: int
    type: str


@dataclass(frozen=True)
class AccountSummary:
    account_id: str
    net_cents: int
    posted_count: int
    rejected_count: int
