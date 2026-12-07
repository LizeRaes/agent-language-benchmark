package io.alb.pipeline;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransactionPipelineHiddenTest {

    @Test
    void emptyInput() {
        assertTrue(new TransactionPipeline().summarize(List.of()).isEmpty());
    }

    @Test
    void overdraftIsAllowed() {
        List<AccountSummary> summaries = new TransactionPipeline().summarize(List.of(
                new Transaction("a", 10, "WITHDRAW")
        ));
        assertEquals(-10, summaries.get(0).netCents);
        assertEquals(1, summaries.get(0).postedCount);
    }

    @Test
    void blankAccountGroupsAsEmptyString() {
        List<AccountSummary> summaries = new TransactionPipeline().summarize(List.of(
                new Transaction("  ", 10, "DEPOSIT"),
                new Transaction("", 5, "DEPOSIT")
        ));
        assertEquals(1, summaries.size());
        assertEquals("", summaries.get(0).accountId);
        assertEquals(0, summaries.get(0).netCents);
        assertEquals(2, summaries.get(0).rejectedCount);
    }

    @Test
    void sortIsLexicographic() {
        List<AccountSummary> summaries = new TransactionPipeline().summarize(List.of(
                new Transaction("c", 1, "DEPOSIT"),
                new Transaction("a", 1, "DEPOSIT"),
                new Transaction("b", 1, "DEPOSIT")
        ));
        assertEquals(List.of("a", "b", "c"), summaries.stream().map(row -> row.accountId).toList());
    }

    @Test
    void largeDeterministicBatch() {
        List<Transaction> txs = new ArrayList<>();
        for (int i = 0; i < 5_000; i++) {
            txs.add(new Transaction("acc-" + (i % 17), 1 + (i % 9), i % 3 == 0 ? "WITHDRAW" : "DEPOSIT"));
            if (i % 11 == 0) {
                txs.add(new Transaction("acc-" + (i % 17), 0, "DEPOSIT"));
            }
        }
        List<AccountSummary> summaries = new TransactionPipeline().summarize(txs);
        List<AccountSummary> expected = reference(txs);
        assertEquals(expected.size(), summaries.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i).accountId, summaries.get(i).accountId);
            assertEquals(expected.get(i).netCents, summaries.get(i).netCents);
            assertEquals(expected.get(i).postedCount, summaries.get(i).postedCount);
            assertEquals(expected.get(i).rejectedCount, summaries.get(i).rejectedCount);
        }
    }

    private static List<AccountSummary> reference(List<Transaction> txs) {
        java.util.Map<String, long[]> acc = new java.util.TreeMap<>();
        for (Transaction tx : txs) {
            String id = tx.accountId == null || tx.accountId.isBlank() ? "" : tx.accountId;
            long[] row = acc.computeIfAbsent(id, key -> new long[3]);
            boolean valid = tx.accountId != null && !tx.accountId.isBlank()
                    && tx.amountCents > 0
                    && ("DEPOSIT".equals(tx.type) || "WITHDRAW".equals(tx.type));
            if (!valid) {
                row[2]++;
                continue;
            }
            row[1]++;
            row[0] += "DEPOSIT".equals(tx.type) ? tx.amountCents : -tx.amountCents;
        }
        List<AccountSummary> out = new ArrayList<>();
        acc.forEach((id, row) -> out.add(new AccountSummary(id, row[0], row[1], row[2])));
        return out;
    }
}
