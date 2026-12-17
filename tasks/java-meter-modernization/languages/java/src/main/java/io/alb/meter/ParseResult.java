package io.alb.meter;

public interface ParseResult {
    final class Accepted implements ParseResult {
        private final Reading reading;

        public Accepted(Reading reading) {
            this.reading = reading;
        }

        public Reading reading() {
            return reading;
        }
    }

    final class Rejected implements ParseResult {
        private final String reason;

        public Rejected(String reason) {
            this.reason = reason;
        }

        public String reason() {
            return reason;
        }
    }
}
