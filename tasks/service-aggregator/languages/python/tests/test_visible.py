import unittest

from aggregator.backend import Backend
from aggregator.service_aggregator import ServiceAggregator


class OkBackend(Backend):
    def fetch(self, service_id: str) -> str:
        return "ok-" + service_id


class MixedBackend(Backend):
    def fetch(self, service_id: str) -> str:
        if service_id == "bad":
            raise RuntimeError("boom")
        return "ok-" + service_id


class VisibleAggregatorTest(unittest.TestCase):
    def test_gathers_in_input_order(self):
        results = ServiceAggregator(OkBackend()).gather(["b", "a"], 1000, 4)
        self.assertEqual("b", results[0].id)
        self.assertEqual("ok-b", results[0].value)
        self.assertEqual("a", results[1].id)
        self.assertTrue(results[0].ok)
        self.assertFalse(results[0].cancelled)

    def test_backend_failure_is_isolated(self):
        results = ServiceAggregator(MixedBackend()).gather(["good", "bad"], 1000, 2)
        self.assertTrue(results[0].ok)
        self.assertFalse(results[1].ok)
        self.assertEqual("bad", results[1].id)


if __name__ == "__main__":
    unittest.main()
