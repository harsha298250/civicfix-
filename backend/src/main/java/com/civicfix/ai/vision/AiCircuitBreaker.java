package com.civicfix.ai.vision;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Stage B: Circuit Breaker for External AI Model Providers
 * Prevents cascading delays, thread pool exhaustion, and quota burning during upstream provider outages.
 * 
 * States:
 * - CLOSED: Normal operation. Successes reset failure count.
 * - OPEN: After failure threshold (default 3 consecutive 5xx or timeouts), requests fast-fail immediately without calling remote API.
 * - HALF_OPEN: After recovery cooldown (default 30 seconds), allows a probe request to test provider health.
 */
@Component
public class AiCircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(AiCircuitBreaker.class);

    private static final int FAILURE_THRESHOLD = 3;
    private static final long COOLDOWN_WINDOW_MS = 30_000L; // 30 seconds

    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicLong openUntilTimestamp = new AtomicLong(0L);

    public enum State {
        CLOSED, OPEN, HALF_OPEN
    }

    public State getState() {
        long now = System.currentTimeMillis();
        long openUntil = openUntilTimestamp.get();
        if (openUntil > 0) {
            if (now < openUntil) {
                return State.OPEN;
            } else {
                return State.HALF_OPEN;
            }
        }
        return State.CLOSED;
    }

    public boolean allowExecution() {
        State state = getState();
        if (state == State.OPEN) {
            log.warn("AI Circuit Breaker is OPEN. Fast-failing external vision call.");
            return false;
        }
        return true;
    }

    public void recordSuccess() {
        consecutiveFailures.set(0);
        openUntilTimestamp.set(0L);
    }

    public void recordFailure(Throwable t) {
        int failures = consecutiveFailures.incrementAndGet();
        if (failures >= FAILURE_THRESHOLD) {
            long openUntil = System.currentTimeMillis() + COOLDOWN_WINDOW_MS;
            openUntilTimestamp.set(openUntil);
            log.warn("AI Circuit Breaker tripped OPEN until {} after {} consecutive failures: {}",
                    openUntil, failures, t != null ? t.getMessage() : "Unknown");
        }
    }

    public void reset() {
        consecutiveFailures.set(0);
        openUntilTimestamp.set(0L);
    }

    public int getConsecutiveFailures() {
        return consecutiveFailures.get();
    }
}
