package io.github.lizeraes.alb.config;

import io.github.lizeraes.alb.experiment.ExperimentService;
import io.github.lizeraes.alb.experiment.LiveProgressService;
import io.github.lizeraes.alb.persistence.DatabaseBackupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

@Component
public class PersistenceLifecycle implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(PersistenceLifecycle.class);

    private final ExperimentService experiments;
    private final LiveProgressService live;
    private final DatabaseBackupService backups;
    private volatile boolean running;

    public PersistenceLifecycle(
            ExperimentService experiments,
            LiveProgressService live,
            DatabaseBackupService backups
    ) {
        this.experiments = experiments;
        this.live = live;
        this.backups = backups;
    }

    @Override
    public void start() {
        experiments.recoverAfterRestart();
        backups.backupIfDue();
        running = true;
        log.info("SQLite is durable across restarts. Daily copies go to {}", backups.status().get("dir"));
    }

    @Override
    public void stop() {
        running = false;
        live.flushAll();
        backups.checkpoint();
        backups.backupIfDue();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return 20;
    }
}
