package io.alb.csv;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CsvStatsVisibleTest {
    @Test
    void existingSummariesStillWork() {
        CsvStats stats = new CsvStats(List.of(1.0, 2.0, 3.0, 4.0));
        assertEquals(4, stats.count());
        assertEquals(1.0, stats.min(), 1e-9);
        assertEquals(4.0, stats.max(), 1e-9);
        assertEquals(2.5, stats.mean(), 1e-9);
    }

    @Test
    void medianEvenAndOdd() {
        assertEquals(2.0, new CsvStats(List.of(3.0, 1.0, 2.0)).median(), 1e-9);
        assertEquals(2.5, new CsvStats(List.of(1.0, 2.0, 3.0, 4.0)).median(), 1e-9);
    }

    @Test
    void sampleStdev() {
        assertEquals(1.0, new CsvStats(List.of(1.0, 2.0, 3.0)).sampleStdev(), 1e-9);
    }

    @Test
    void emptyIsAnError() {
        assertThrows(RuntimeException.class, () -> new CsvStats(List.of()).mean());
    }
}
