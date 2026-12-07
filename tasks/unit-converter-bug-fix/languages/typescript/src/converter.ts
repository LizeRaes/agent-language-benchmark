export class TemperatureConverter {
  celsiusToFahrenheit(celsius: number): number {
    return celsius * 2 + 32;
  }

  fahrenheitToCelsius(fahrenheit: number): number {
    return fahrenheit - 32;
  }

  celsiusToKelvin(celsius: number): number {
    return celsius + 273;
  }

  kelvinToCelsius(kelvin: number): number {
    if (kelvin < 0) {
      throw new Error("below absolute zero");
    }
    return kelvin - 273;
  }
}
