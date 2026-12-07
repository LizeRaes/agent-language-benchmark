package io.alb.pipeline;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TransactionPipelineVisibleTest {

    @Test
    void depositsAndWithdrawalsNet() {
        TransactionPipeline pipeline = new TransactionPipeline();
        List<AccountSummary> summaries = pipeline.summarize(List.of(
                new Transaction("a", 100, "DEPOSIT"),
                new Transaction("a", 40, "WITHDRAW"),
                new Transaction("b", 10, "DEPOSIT")
        ));
        assertEquals(2, summaries.size());
        assertEquals("a", summaries.get(0).accountId);
        assertEquals(60, summaries.get(0).netCents);
        assertEquals(2, summaries.get(0).postedCount);
        assertEquals(0, summaries.get(0).rejectedCount);
        assertEquals("b", summaries.get(1).accountId);
        assertEquals(10, summaries.get(1).netCents);
    }

    @Test
    void rejectedRowsDoNotChangeNet() {
        TransactionPipeline pipeline = new TransactionPipeline();
        List<AccountSummary> summaries = pipeline.summarize(List.of(
                new Transaction("a", 50, "DEPOSIT"),
                new Transaction("a", 0, "DEPOSIT"),
                new Transaction("a", 10, "FLIP")
        ));
        assertEquals(1, summaries.size());
        assertEquals(50, summaries.get(0).netCents);
        assertEquals(1, summaries.get(0).postedCount);
        assertEquals(2, summaries.get(0).rejectedCount);
    }
}
