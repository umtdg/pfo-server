package com.umtdg.pfo.fund;

import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskExecutor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.umtdg.pfo.DateRange;
import com.umtdg.pfo.exception.UpdateFundsException;

@Component
public class FundUpdater {
    private final Logger logger = LoggerFactory.getLogger(FundUpdater.class);

    private final FundService service;
    private final TaskExecutor executor;

    private final AtomicBoolean running = new AtomicBoolean(false);

    public FundUpdater(FundService service, TaskExecutor executor) {
        this.service = service;
        this.executor = executor;
    }

    public DateRange start(DateRange range) throws UpdateFundsException {
        DateRange resolved = service.resolveUpdateRange(range);

        if (!running.compareAndSet(false, true)) {
            throw new UpdateFundsException(
                "A fund update is already running", HttpStatus.CONFLICT
            );
        }

        try {
            executor.execute(() -> run(resolved));
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }

        return resolved;
    }

    private void run(DateRange range) {
        try {
            service.updateFunds(range);
            logger.info("[{}] Finished updating funds", range);
        } catch (RuntimeException e) {
            logger.error("[{}] Failed to update funds", range, e);
        } finally {
            running.set(false);
        }
    }
}
