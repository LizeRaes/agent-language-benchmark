package io.alb.meter;

import java.util.Objects;

public final class Reading {
    private final String meter;
    private final int watts;

    public Reading(String meter, int watts) {
        if (meter == null || meter.trim().isEmpty() || watts < 0) {
            throw new IllegalArgumentException("Invalid reading");
        }
        this.meter = meter;
        this.watts = watts;
    }

    public String meter() {
        return meter;
    }

    public int watts() {
        return watts;
    }

    @Override
    public boolean equals(Object value) {
        if (!(value instanceof Reading)) {
            return false;
        }
        Reading other = (Reading) value;
        return watts == other.watts && meter.equals(other.meter);
    }

    @Override
    public int hashCode() {
        return Objects.hash(meter, watts);
    }
}
