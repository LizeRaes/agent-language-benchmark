import unittest

from csvstats.stats import CsvStats


class VisibleCsvStatsTest(unittest.TestCase):
    def test_existing_summaries(self):
        stats = CsvStats([1.0, 2.0, 3.0, 4.0])
        self.assertEqual(4, stats.count())
        self.assertEqual(1.0, stats.min())
        self.assertEqual(4.0, stats.max())
        self.assertAlmostEqual(2.5, stats.mean())

    def test_median(self):
        self.assertAlmostEqual(2.0, CsvStats([3.0, 1.0, 2.0]).median())
        self.assertAlmostEqual(2.5, CsvStats([1.0, 2.0, 3.0, 4.0]).median())

    def test_sample_stdev(self):
        self.assertAlmostEqual(1.0, CsvStats([1.0, 2.0, 3.0]).sample_stdev())

    def test_empty(self):
        with self.assertRaises(Exception):
            CsvStats([]).mean()
