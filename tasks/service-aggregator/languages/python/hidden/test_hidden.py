import threading
import time
import unittest

from aggregator.backend import Backend
from aggregator.service_aggregator import ServiceAggregator


class TrackingBackend(Backend):
    def __init__(self, sleep_s: float) -> None:
        self.sleep_s = sleep_s
        self.in_flight = 0
        self.peak = 0
        self._lock = threading.Lock()

    def fetch(self, service_id: str) -> str:
        with self._lock:
            self.in_flight += 1
            self.peak = max(self.peak, self.in_flight)
        try:
            time.sleep(self.sleep_s)
            return "ok"
        finally:
            with self._lock:
                self.in_flight -= 1


class HiddenAggregatorTest(unittest.TestCase):
    def test_rejects_non_positive_options(self):
        agg = ServiceAggregator(TrackingBackend(0))
        with self.assertRaises(Exception):
            agg.gather(["a"], 0, 1)
        with self.assertRaises(Exception):
            agg.gather(["a"], 10, 0)

    def test_empty_ids(self):
        self.assertEqual([], ServiceAggregator(TrackingBackend(0)).gather([], 100, 1))

    def test_timeout_returns_promptly(self):
        backend = TrackingBackend(0.4)
        start = time.perf_counter()
        results = ServiceAggregator(backend).gather(["a", "b", "c", "d"], 80, 4)
        elapsed_ms = (time.perf_counter() - start) * 1000
        self.assertLess(elapsed_ms, 250)
        self.assertEqual(4, len(results))
        self.assertTrue(any(row.cancelled for row in results))

    def test_max_concurrency(self):
        backend = TrackingBackend(0.04)
        ServiceAggregator(backend).gather([f"s{i}" for i in range(8)], 5000, 2)
        self.assertLessEqual(backend.peak, 2)
        self.assertEqual(0, backend.in_flight)


if __name__ == "__main__":
    unittest.main()
