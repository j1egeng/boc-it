package com.bocit.bdap.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.PreDestroy;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Capacity-bounded recovery dispatcher.
 * The scheduler thread never runs remote calls; each worker acquires its lease only when execution starts.
 */
@Component
@Profile("local")
@EnableScheduling
@ConditionalOnProperty(name = "bocit.recovery.enabled", matchIfMissing = true)
public class ApprovalRecoveryWorker {
    private static final Logger LOG = LoggerFactory.getLogger(ApprovalRecoveryWorker.class);
    private final ApprovalService service;
    private final RecoveryStore store;
    private final RecoveryMetrics metrics;
    private final int threads;
    private final int queueCapacity;
    private final int batchSize;
    private final ThreadPoolExecutor executor;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    @Autowired
    public ApprovalRecoveryWorker(ApprovalService service, RecoveryStore store, RecoveryMetrics metrics,
            @Value("${bocit.recovery.threads:4}") int threads,
            @Value("${bocit.recovery.queue-capacity:16}") int queueCapacity,
            @Value("${bocit.recovery.batch-size:20}") int batchSize) {
        if (threads < 1 || queueCapacity < 1 || batchSize < 1) {
            throw new IllegalArgumentException("Invalid recovery pool configuration");
        }
        this.service = service;
        this.store = store;
        this.metrics = metrics == null ? new RecoveryMetrics() : metrics;
        this.threads = threads;
        this.queueCapacity = queueCapacity;
        this.batchSize = batchSize;
        AtomicInteger seq = new AtomicInteger(1);
        ThreadFactory factory = task -> {
            Thread t = new Thread(task, "approval-recovery-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        this.executor = new ThreadPoolExecutor(
                threads, threads, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity), factory, new ThreadPoolExecutor.AbortPolicy());
    }

    @Scheduled(fixedDelayString = "${bocit.recovery.scan-delay-ms:1000}")
    public void recover() {
        int capacity = threads + queueCapacity;
        int free = capacity - inFlight.size();
        long oldestWaitMs = store.oldestDueWaitMs();
        if (free <= 0) {
            LOG.info("Recovery scan saturated active={}/{} queue={}/{} inFlight={} oldestDueWaitMs={}",
                    executor.getActiveCount(), threads, executor.getQueue().size(), queueCapacity,
                    inFlight.size(), oldestWaitMs);
            return;
        }
        int fetchLimit = Math.min(200, inFlight.size() + Math.min(batchSize, free));
        List<String> due = store.due(fetchLimit);
        int dispatched = 0;
        int skipped = 0;
        int rejected = 0;
        for (String id : due) {
            if (dispatched >= free) break;
            if (!inFlight.add(id)) {
                skipped++;
                continue;
            }
            try {
                executor.execute(() -> runOne(id));
                dispatched++;
                metrics.recordDispatch();
            } catch (RejectedExecutionException ex) {
                inFlight.remove(id);
                rejected++;
                metrics.recordRejected();
                break;
            } catch (RuntimeException | Error ex) {
                inFlight.remove(id);
                throw ex;
            }
        }
        if (!due.isEmpty() || !inFlight.isEmpty() || rejected > 0) {
            LOG.info("Recovery scan due={} dispatched={} skippedInFlight={} rejected={} active={}/{} queue={}/{} oldestDueWaitMs={}",
                    due.size(), dispatched, skipped, rejected,
                    executor.getActiveCount(), threads, executor.getQueue().size(), queueCapacity, oldestWaitMs);
        }
    }

    private void runOne(String id) {
        try {
            service.attempt(id);
        } catch (RuntimeException ex) {
            LOG.error("Could not process recovery job {}", id, ex);
        } finally {
            inFlight.remove(id);
        }
    }

    public Map<String, Object> metricsSnapshot() {
        return metrics.snapshot(
                executor.getActiveCount(),
                threads,
                executor.getQueue().size(),
                queueCapacity,
                inFlight.size(),
                store.oldestDueWaitMs());
    }

    int inFlightCount() {
        return inFlight.size();
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
        inFlight.clear();
    }
}
