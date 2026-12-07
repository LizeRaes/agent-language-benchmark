import threading
import unittest

from inventory.stock import Inventory


class HiddenInventoryTest(unittest.TestCase):
    def test_two_skus(self):
        inv = Inventory()
        inv.stock("a", 4)
        inv.stock("b", 6)
        a = []
        b = []
        barrier = threading.Barrier(40)

        def worker():
            barrier.wait()
            if inv.reserve("a", 1):
                a.append(1)
            if inv.reserve("b", 1):
                b.append(1)

        threads = [threading.Thread(target=worker) for _ in range(40)]
        for thread in threads:
            thread.start()
        for thread in threads:
            thread.join()
        self.assertEqual(4, len(a))
        self.assertEqual(6, len(b))
        self.assertEqual(0, inv.available("a"))
        self.assertEqual(0, inv.available("missing"))
