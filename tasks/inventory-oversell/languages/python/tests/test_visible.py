import threading
import unittest

from inventory.stock import Inventory


class VisibleInventoryTest(unittest.TestCase):
    def test_sequential(self):
        inv = Inventory()
        inv.stock("sku", 5)
        self.assertTrue(inv.reserve("sku", 3))
        self.assertEqual(2, inv.available("sku"))
        self.assertFalse(inv.reserve("sku", 3))

    def test_concurrent_does_not_oversell(self):
        inv = Inventory()
        inv.stock("widget", 8)
        ok = []
        barrier = threading.Barrier(32)

        def worker():
            barrier.wait()
            if inv.reserve("widget", 1):
                ok.append(1)

        threads = [threading.Thread(target=worker) for _ in range(32)]
        for thread in threads:
            thread.start()
        for thread in threads:
            thread.join()
        self.assertEqual(8, len(ok))
        self.assertEqual(0, inv.available("widget"))
        self.assertEqual(8, inv.reserved("widget"))
