import unittest

from pipeline.models import AccountSummary, Transaction
from pipeline.transaction_pipeline import TransactionPipeline


def reference(txs: list[Transaction]) -> list[AccountSummary]:
    acc: dict[str, list[int]] = {}
    for tx in txs:
        account_id = "" if tx.account_id is None or str(tx.account_id).strip() == "" else tx.account_id
        row = acc.setdefault(account_id, [0, 0, 0])
        valid = tx.account_id is not None and str(tx.account_id).strip() != "" and tx.amount_cents > 0 and tx.type in ("DEPOSIT", "WITHDRAW")
        if not valid:
            row[2] += 1
            continue
        row[1] += 1
        row[0] += tx.amount_cents if tx.type == "DEPOSIT" else -tx.amount_cents
    return [AccountSummary(account_id, row[0], row[1], row[2]) for account_id, row in sorted(acc.items())]


class HiddenPipelineTest(unittest.TestCase):
    def test_empty(self):
        self.assertEqual([], TransactionPipeline().summarize([]))

    def test_overdraft(self):
        summaries = TransactionPipeline().summarize([Transaction("a", 10, "WITHDRAW")])
        self.assertEqual(-10, summaries[0].net_cents)

    def test_blank_account(self):
        summaries = TransactionPipeline().summarize([
            Transaction("  ", 10, "DEPOSIT"),
            Transaction("", 5, "DEPOSIT"),
        ])
        self.assertEqual(1, len(summaries))
        self.assertEqual("", summaries[0].account_id)
        self.assertEqual(2, summaries[0].rejected_count)

    def test_sort(self):
        summaries = TransactionPipeline().summarize([
            Transaction("c", 1, "DEPOSIT"),
            Transaction("a", 1, "DEPOSIT"),
            Transaction("b", 1, "DEPOSIT"),
        ])
        self.assertEqual(["a", "b", "c"], [row.account_id for row in summaries])

    def test_large_batch(self):
        txs = []
        for i in range(5000):
            txs.append(Transaction(f"acc-{i % 17}", 1 + (i % 9), "WITHDRAW" if i % 3 == 0 else "DEPOSIT"))
            if i % 11 == 0:
                txs.append(Transaction(f"acc-{i % 17}", 0, "DEPOSIT"))
        got = TransactionPipeline().summarize(txs)
        expected = reference(txs)
        self.assertEqual(len(expected), len(got))
        for left, right in zip(expected, got):
            self.assertEqual(left, right)


if __name__ == "__main__":
    unittest.main()
