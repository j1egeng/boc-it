package com.bocit.bdap.service;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Thread-safe operational metrics for durable recovery execution. */
@Component
public class RecoveryMetrics {
    private final AtomicLong acquireSuccess = new AtomicLong();
    private final AtomicLong acquireConflict = new AtomicLong();
    private final AtomicLong dispatched = new AtomicLong();
    private final AtomicLong rejected = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong manualEscalated = new AtomicLong();
    private final AtomicLong manualRequeued = new AtomicLong();
    private final AtomicLong processedCount = new AtomicLong();
    private final AtomicLong totalProcessingMs = new AtomicLong();
    private final AtomicLong maxProcessingMs = new AtomicLong();

    void recordAcquire(boolean success) {
        if (success) acquireSuccess.incrementAndGet();
        else acquireConflict.incrementAndGet();
    }

    void recordDispatch() {
        dispatched.incrementAndGet();
    }

    void recordRejected() {
        rejected.incrementAndGet();
    }

    void recordProcessed(long durationMs, boolean success) {
        long clamped = Math.max(0L, durationMs);
        processedCount.incrementAndGet();
        totalProcessingMs.addAndGet(clamped);
        maxProcessingMs.accumulateAndGet(clamped, Math::max);
        if (success) completed.incrementAndGet();
        else failed.incrementAndGet();
    }

    void recordManualEscalated() {
        manualEscalated.incrementAndGet();
    }

    void recordManualRequeue() {
        manualRequeued.incrementAndGet();
    }

    public Map<String, Object> snapshot(int activeThreads, int maxThreads, int queueDepth,
            int queueCapacity, int inFlight, long oldestDueWaitMs) {
        long count = processedCount.get();
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("activeThreads", activeThreads);
        map.put("maxThreads", maxThreads);
        map.put("queueDepth", queueDepth);
        map.put("queueCapacity", queueCapacity);
        map.put("inFlight", inFlight);
        map.put("oldestDueWaitMs", oldestDueWaitMs);
        map.put("acquireSuccess", acquireSuccess.get());
        map.put("acquireConflict", acquireConflict.get());
        map.put("dispatched", dispatched.get());
        map.put("rejected", rejected.get());
        map.put("completed", completed.get());
        map.put("failed", failed.get());
        map.put("manualEscalated", manualEscalated.get());
        map.put("manualRequeued", manualRequeued.get());
        map.put("processedCount", count);
        map.put("avgProcessingMs", count == 0 ? 0.0 : Math.round((totalProcessingMs.get() * 100.0) / count) / 100.0);
        map.put("maxProcessingMs", maxProcessingMs.get());
        return map;
    }
}
