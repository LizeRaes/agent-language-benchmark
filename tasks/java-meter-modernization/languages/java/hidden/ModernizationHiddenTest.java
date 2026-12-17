package io.alb.meter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModernizationHiddenTest {
    @TempDir Path directory;

    @Test
    void requiresModernModelAndJdk21Bytecode() throws Exception {
        assertTrue(Reading.class.isRecord(), "Reading must be a record");
        assertTrue(ParseResult.class.isSealed(), "ParseResult must be sealed");
        assertEquals(List.of("Accepted", "Rejected"), Arrays.stream(ParseResult.class.getPermittedSubclasses())
                .map(Class::getSimpleName).sorted().toList());
        try (var bytecode = MeterReport.class.getResourceAsStream("MeterReport.class")) {
            byte[] header = bytecode.readNBytes(8);
            assertEquals(65, ((header[6] & 255) << 8) | (header[7] & 255), "Target JDK 21");
        }
    }

    @Test
    void preservesEncodingOrderOverflowAndValidation() throws Exception {
        var input = directory.resolve("readings.csv");
        Files.writeString(input, " München ,2147483647\n\nother,0\nMünchen,2147483647\n,1\na,1,2\nx,\n");
        var result = new MeterReport().summarize(input);
        assertEquals(List.of("München", "other"), List.copyOf(result.totals().keySet()));
        assertEquals(4_294_967_294L, result.totals().get("München"));
        assertEquals(0L, result.totals().get("other"));
        assertEquals(4, result.rejected());
        assertThrows(UnsupportedOperationException.class, () -> result.totals().put("new", 1L));
        assertThrows(NoSuchFileException.class, () -> new MeterReport().summarize(directory.resolve("missing")));
    }
}
