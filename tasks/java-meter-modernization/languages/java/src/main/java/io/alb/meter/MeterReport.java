package io.alb.meter;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MeterReport {

    public ParseResult parse(String line) {
        String[] fields = line.split(",", -1);
        if (fields.length != 2) {
            return new ParseResult.Rejected("Expected two fields");
        }
        try {
            int watts = Integer.parseInt(fields[1].trim());
            return new ParseResult.Accepted(new Reading(fields[0].trim(), watts));
        } catch (IllegalArgumentException invalid) {
            return new ParseResult.Rejected("Invalid reading");
        }
    }

    public Summary summarize(Path input) throws IOException {
        Map<String, Long> totals = new LinkedHashMap<>();
        int rejected = 0;
        BufferedReader reader = Files.newBufferedReader(input, StandardCharsets.UTF_8);
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                ParseResult result = parse(line);
                if (result instanceof ParseResult.Accepted) {
                    Reading reading = ((ParseResult.Accepted) result).reading();
                    Long previous = totals.get(reading.meter());
                    totals.put(reading.meter(), (previous == null ? 0L : previous) + reading.watts());
                } else {
                    rejected++;
                }
            }
        } finally {
            reader.close();
        }
        return new Summary(totals, rejected);
    }

    public static final class Summary {
        private final Map<String, Long> totals;
        private final int rejected;

        public Summary(Map<String, Long> totals, int rejected) {
            this.totals = Collections.unmodifiableMap(new LinkedHashMap<>(totals));
            this.rejected = rejected;
        }

        public Map<String, Long> totals() {
            return totals;
        }

        public int rejected() {
            return rejected;
        }
    }
}
