import unittest

from csvstats.stats import CsvStats


class HiddenCsvStatsTest(unittest.TestCase):
    def test_single_value(self):
        self.assertAlmostEqual(7.0, CsvStats([7.0]).median())
        with self.assertRaises(Exception):
            CsvStats([7.0]).sample_stdev()

    def test_unsorted_median(self):
        self.assertAlmostEqual(4.0, CsvStats([9.0, 1.0, 4.0]).median())
