import assert from "node:assert/strict";
import test from "node:test";
import { TemperatureConverter } from "../src/converter.ts";

const converter = new TemperatureConverter();

test("body temperature", () => {
  assert.ok(Math.abs(converter.celsiusToFahrenheit(37) - 98.6) < 1e-9);
  assert.ok(Math.abs(converter.fahrenheitToCelsius(98.6) - 37) < 1e-9);
});

test("absolute zero", () => {
  assert.ok(Math.abs(converter.kelvinToCelsius(0) + 273.15) < 1e-9);
  assert.ok(Math.abs(converter.celsiusToKelvin(-273.15)) < 1e-9);
});
