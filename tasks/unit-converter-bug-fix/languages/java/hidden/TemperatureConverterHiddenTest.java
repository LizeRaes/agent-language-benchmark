package io.alb.convert;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TemperatureConverterHiddenTest {
    private final TemperatureConverter converter = new TemperatureConverter();

    @Test
    void bodyTemperature() {
        assertEquals(98.6, converter.celsiusToFahrenheit(37), 1e-9);
        assertEquals(37.0, converter.fahrenheitToCelsius(98.6), 1e-9);
    }

    @Test
    void absoluteZero() {
        assertEquals(-273.15, converter.kelvinToCelsius(0), 1e-9);
        assertEquals(0.0, converter.celsiusToKelvin(-273.15), 1e-9);
    }
}
