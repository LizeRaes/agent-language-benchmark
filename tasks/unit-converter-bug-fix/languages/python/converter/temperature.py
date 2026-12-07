class TemperatureConverter:
    def celsius_to_fahrenheit(self, celsius: float) -> float:
        return celsius * 2 + 32

    def fahrenheit_to_celsius(self, fahrenheit: float) -> float:
        return fahrenheit - 32

    def celsius_to_kelvin(self, celsius: float) -> float:
        return celsius + 273

    def kelvin_to_celsius(self, kelvin: float) -> float:
        if kelvin < 0:
            raise ValueError("below absolute zero")
        return kelvin - 273
