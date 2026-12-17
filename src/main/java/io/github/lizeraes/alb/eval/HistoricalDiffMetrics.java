package io.github.lizeraes.alb.eval;

import io.github.lizeraes.alb.artifact.ArtifactStore;
import io.github.lizeraes.alb.persistence.RunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;

@Component
public class HistoricalDiffMetrics implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(HistoricalDiffMetrics.class);

    private final RunRepository runs;
    private final ArtifactStore artifacts;
    private final TransactionTemplate transactions;

    public HistoricalDiffMetrics(RunRepository runs, ArtifactStore artifacts, PlatformTransactionManager transactions) {
        this.runs = runs;
        this.artifacts = artifacts;
        this.transactions = new TransactionTemplate(transactions);
    }

    @Override
    public void run(ApplicationArguments args) {
        int corrected = 0;
        for (var patch : runs.historicalDiffArtifacts()) {
            String runId = (String) patch.get("run_id");
            try {
                var stats = DiffService.historicalCounts(artifacts.storedPath(runId, (String) patch.get("path")));
                if (stats.isEmpty()) continue;
                var counts = stats.get();
                boolean updated = Boolean.TRUE.equals(transactions.execute(transaction ->
                        runs.correctDiffMetrics(runId, counts.added(), counts.removed(), counts.files())));
                if (updated) corrected++;
            } catch (IOException | IllegalArgumentException unreadable) {
                // The stored patch may be omitted from a published dataset, or incomplete.
            }
        }
        if (corrected > 0) log.info("Corrected source change counts for {} stored runs", corrected);
    }
}
