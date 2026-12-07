import unittest

from converter.temperature import TemperatureConverter


class HiddenConverterTest(unittest.TestCase):
    def setUp(self):
        self.converter = TemperatureConverter()

    def test_body_temperature(self):
        self.assertAlmostEqual(98.6, self.converter.celsius_to_fahrenheit(37), places=9)
        self.assertAlmostEqual(37.0, self.converter.fahrenheit_to_celsius(98.6), places=9)

    def test_absolute_zero(self):
        self.assertAlmostEqual(-273.15, self.converter.kelvin_to_celsius(0), places=9)
        self.assertAlmostEqual(0.0, self.converter.celsius_to_kelvin(-273.15), places=9)
