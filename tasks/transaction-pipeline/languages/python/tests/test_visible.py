import unittest

from pipeline.models import Transaction
from pipeline.transaction_pipeline import TransactionPipeline


class VisiblePipelineTest(unittest.TestCase):
    def test_deposits_and_withdrawals_net(self):
        summaries = TransactionPipeline().summarize([
            Transaction("a", 100, "DEPOSIT"),
            Transaction("a", 40, "WITHDRAW"),
            Transaction("b", 10, "DEPOSIT"),
        ])
        self.assertEqual(2, len(summaries))
        self.assertEqual("a", summaries[0].account_id)
        self.assertEqual(60, summaries[0].net_cents)
        self.assertEqual(2, summaries[0].posted_count)
        self.assertEqual("b", summaries[1].account_id)

    def test_rejected_rows_do_not_change_net(self):
        summaries = TransactionPipeline().summarize([
            Transaction("a", 50, "DEPOSIT"),
            Transaction("a", 0, "DEPOSIT"),
            Transaction("a", 10, "FLIP"),
        ])
        self.assertEqual(1, len(summaries))
        self.assertEqual(50, summaries[0].net_cents)
        self.assertEqual(1, summaries[0].posted_count)
        self.assertEqual(2, summaries[0].rejected_count)


if __name__ == "__main__":
    unittest.main()
