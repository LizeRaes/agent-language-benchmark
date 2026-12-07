import assert from "node:assert/strict";
import test from "node:test";
import { TemperatureConverter } from "../src/converter.ts";

const converter = new TemperatureConverter();

test("freezing point", () => {
  assert.equal(converter.celsiusToFahrenheit(0), 32);
  assert.equal(converter.fahrenheitToCelsius(32), 0);
  assert.equal(converter.celsiusToKelvin(0), 273.15);
});

test("boiling point", () => {
  assert.equal(converter.celsiusToFahrenheit(100), 212);
  assert.equal(converter.kelvinToCelsius(373.15), 100);
});

test("rejects negative kelvin", () => {
  assert.throws(() => converter.kelvinToCelsius(-0.01));
});
