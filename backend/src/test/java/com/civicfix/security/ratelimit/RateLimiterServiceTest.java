package com.civicfix.security.ratelimit;

import io.github.bucket4j.ConsumptionProbe;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimiterServiceTest {

    @Test
    void tryConsumeEnforcesCapacityAndResetsCleanly() {
        RateLimiterService service = new RateLimiterService();

        ConsumptionProbe first = service.tryConsume("login:test-user", 2, Duration.ofMinutes(1));
        ConsumptionProbe second = service.tryConsume("login:test-user", 2, Duration.ofMinutes(1));
        ConsumptionProbe third = service.tryConsume("login:test-user", 2, Duration.ofMinutes(1));

        assertTrue(first.isConsumed());
        assertTrue(second.isConsumed());
        assertFalse(third.isConsumed());

        service.reset("login:test-user");
        ConsumptionProbe afterReset = service.tryConsume("login:test-user", 2, Duration.ofMinutes(1));
        assertTrue(afterReset.isConsumed());
    }

    @Test
    void resolveBucketEvictsWhenExceedingMaxBuckets() {
        RateLimiterService service = new RateLimiterService();
        for (int i = 0; i < 10_050; i++) {
            service.tryConsume("ip:10.0.0." + i, 5, Duration.ofMinutes(1));
        }
        ConsumptionProbe probe = service.tryConsume("ip:fresh-client", 5, Duration.ofMinutes(1));
        assertTrue(probe.isConsumed());
        service.clearAll();
    }
}
