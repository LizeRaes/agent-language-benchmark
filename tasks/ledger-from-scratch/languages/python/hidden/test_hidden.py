import unittest

from ledger.account_ledger import AccountLedger


class HiddenLedgerTest(unittest.TestCase):
    def test_duplicate_and_blank(self):
        ledger = AccountLedger()
        ledger.create_account("a")
        with self.assertRaises(Exception):
            ledger.create_account("a")
        with self.assertRaises(Exception):
            ledger.create_account(" ")

    def test_non_positive_amounts(self):
        ledger = AccountLedger()
        ledger.create_account("a")
        with self.assertRaises(Exception):
            ledger.deposit("a", 0)
        with self.assertRaises(Exception):
            ledger.withdraw("a", -1)

    def test_failed_transfer_is_atomic(self):
        ledger = AccountLedger()
        ledger.create_account("a")
        ledger.create_account("b")
        ledger.deposit("a", 10)
        with self.assertRaises(Exception):
            ledger.transfer("a", "b", 11)
        self.assertEqual(10, ledger.get_balance("a"))
        self.assertEqual(0, ledger.get_balance("b"))

    def test_history_types(self):
        ledger = AccountLedger()
        ledger.create_account("a")
        ledger.create_account("b")
        ledger.deposit("a", 100)
        ledger.transfer("a", "b", 40)
        self.assertEqual("TRANSFER_OUT", ledger.get_transactions("a")[1].type)
        self.assertEqual("TRANSFER_IN", ledger.get_transactions("b")[0].type)

    def test_unknown_account(self):
        ledger = AccountLedger()
        with self.assertRaises(Exception):
            ledger.get_balance("missing")


if __name__ == "__main__":
    unittest.main()
