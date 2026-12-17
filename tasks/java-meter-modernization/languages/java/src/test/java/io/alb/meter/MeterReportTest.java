package io.alb.meter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeterReportTest {
    @TempDir Path directory;

    @Test
    void totalsValidReadingsAndCountsRejections() throws Exception {
        Path input = directory.resolve("readings.csv");
        Files.write(input, "a,10\n invalid\na, 5\nb, 4\n".getBytes(StandardCharsets.UTF_8));
        MeterReport.Summary summary = new MeterReport().summarize(input);
        assertEquals(15L, summary.totals().get("a"));
        assertEquals(4L, summary.totals().get("b"));
        assertEquals(1, summary.rejected());
    }

    @Test
    void rejectsNegativeWattage() {
        assertTrue(new MeterReport().parse("meter,-7") instanceof ParseResult.Rejected);
    }
}
