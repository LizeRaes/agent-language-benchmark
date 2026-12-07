import unittest

from ledger.account_ledger import AccountLedger


class VisibleLedgerTest(unittest.TestCase):
    def test_deposit_then_withdraw(self):
        ledger = AccountLedger()
        ledger.create_account("a")
        ledger.deposit("a", 1000)
        ledger.withdraw("a", 400)
        self.assertEqual(600, ledger.get_balance("a"))
        self.assertEqual(2, len(ledger.get_transactions("a")))

    def test_transfer_moves_funds(self):
        ledger = AccountLedger()
        ledger.create_account("a")
        ledger.create_account("b")
        ledger.deposit("a", 500)
        ledger.transfer("a", "b", 200)
        self.assertEqual(300, ledger.get_balance("a"))
        self.assertEqual(200, ledger.get_balance("b"))

    def test_insufficient_funds(self):
        ledger = AccountLedger()
        ledger.create_account("a")
        ledger.deposit("a", 50)
        with self.assertRaises(Exception):
            ledger.withdraw("a", 51)
        self.assertEqual(50, ledger.get_balance("a"))


if __name__ == "__main__":
    unittest.main()
