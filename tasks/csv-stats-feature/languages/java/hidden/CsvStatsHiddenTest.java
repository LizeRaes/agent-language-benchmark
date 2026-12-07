package io.alb.csv;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CsvStatsHiddenTest {
    @Test
    void singleValueMedian() {
        assertEquals(7.0, new CsvStats(List.of(7.0)).median(), 1e-9);
        assertThrows(RuntimeException.class, () -> new CsvStats(List.of(7.0)).sampleStdev());
    }

    @Test
    void unsortedMedian() {
        assertEquals(4.0, new CsvStats(List.of(9.0, 1.0, 4.0)).median(), 1e-9);
    }
}
