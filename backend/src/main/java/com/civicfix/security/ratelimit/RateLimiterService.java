package com.civicfix.security.ratelimit;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class RateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);

    private static final int MAX_BUCKETS = 10_000;
    private static final long STALE_ENTRY_MILLIS = Duration.ofHours(2).toMillis();

    private record BucketEntry(Bucket bucket, long lastAccessedAt) {}

    private final ConcurrentMap<String, BucketEntry> buckets = new ConcurrentHashMap<>();

    public Bucket resolveBucket(String key, long capacity, Duration duration) {
        long now = System.currentTimeMillis();
        if (buckets.size() >= MAX_BUCKETS) {
            evictStaleEntries(now);
        }
        BucketEntry entry = buckets.compute(key, (k, existing) -> {
            if (existing == null) {
                return new BucketEntry(createBucket(capacity, duration), now);
            }
            return new BucketEntry(existing.bucket(), now);
        });
        return entry.bucket();
    }

    private void evictStaleEntries(long now) {
        buckets.entrySet().removeIf(e -> (now - e.getValue().lastAccessedAt()) > STALE_ENTRY_MILLIS);
        if (buckets.size() >= MAX_BUCKETS) {
            int toRemove = buckets.size() - (MAX_BUCKETS / 2);
            var iterator = buckets.keySet().iterator();
            while (iterator.hasNext() && toRemove > 0) {
                iterator.next();
                iterator.remove();
                toRemove--;
            }
        }
    }

    private Bucket createBucket(long capacity, Duration duration) {
        Bandwidth limit = Bandwidth.builder()
                .capacity(capacity)
                .refillIntervally(capacity, duration)
                .build();
        return Bucket.builder()
                .addLimit(limit)
                .build();
    }

    public ConsumptionProbe tryConsume(String key, long capacity, Duration duration) {
        Bucket bucket = resolveBucket(key, capacity, duration);
        return bucket.tryConsumeAndReturnRemaining(1);
    }

    public void reset(String key) {
        buckets.remove(key);
    }

    public void clearAll() {
        buckets.clear();
    }
}
