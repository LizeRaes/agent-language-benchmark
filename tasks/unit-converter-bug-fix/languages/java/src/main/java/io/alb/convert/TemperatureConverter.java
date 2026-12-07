package io.alb.convert;

public class TemperatureConverter {
    public double celsiusToFahrenheit(double celsius) {
        return celsius * 2 + 32;
    }

    public double fahrenheitToCelsius(double fahrenheit) {
        return fahrenheit - 32;
    }

    public double celsiusToKelvin(double celsius) {
        return celsius + 273;
    }

    public double kelvinToCelsius(double kelvin) {
        if (kelvin < 0) {
            throw new IllegalArgumentException("below absolute zero");
        }
        return kelvin - 273;
    }
}
