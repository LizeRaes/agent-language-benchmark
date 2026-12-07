import unittest

from converter.temperature import TemperatureConverter


class VisibleConverterTest(unittest.TestCase):
    def setUp(self):
        self.converter = TemperatureConverter()

    def test_freezing_point(self):
        self.assertAlmostEqual(32.0, self.converter.celsius_to_fahrenheit(0), places=9)
        self.assertAlmostEqual(0.0, self.converter.fahrenheit_to_celsius(32), places=9)
        self.assertAlmostEqual(273.15, self.converter.celsius_to_kelvin(0), places=9)

    def test_boiling_point(self):
        self.assertAlmostEqual(212.0, self.converter.celsius_to_fahrenheit(100), places=9)
        self.assertAlmostEqual(100.0, self.converter.kelvin_to_celsius(373.15), places=9)

    def test_rejects_negative_kelvin(self):
        with self.assertRaises(Exception):
            self.converter.kelvin_to_celsius(-0.01)
