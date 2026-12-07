package io.alb.convert;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TemperatureConverterVisibleTest {
    private final TemperatureConverter converter = new TemperatureConverter();

    @Test
    void freezingPoint() {
        assertEquals(32.0, converter.celsiusToFahrenheit(0), 1e-9);
        assertEquals(0.0, converter.fahrenheitToCelsius(32), 1e-9);
        assertEquals(273.15, converter.celsiusToKelvin(0), 1e-9);
    }

    @Test
    void boilingPoint() {
        assertEquals(212.0, converter.celsiusToFahrenheit(100), 1e-9);
        assertEquals(100.0, converter.kelvinToCelsius(373.15), 1e-9);
    }

    @Test
    void rejectsNegativeKelvin() {
        assertThrows(RuntimeException.class, () -> converter.kelvinToCelsius(-0.01));
    }
}
