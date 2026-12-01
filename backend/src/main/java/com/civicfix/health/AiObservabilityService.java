package com.civicfix.health;

import com.civicfix.ai.vision.AiCircuitBreaker;
import com.civicfix.ai.vision.VisionTriageProperties;
import com.civicfix.complaint.ComplaintRepository;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Stage E: Infrastructure Health, Observability, and Anomaly Detection Service.
 * Gathers database connection pool metrics, AI queue & reliability metrics,
 * runtime memory pressure, and computes automated operational anomaly flags.
 * STRICTLY ZERO CITIZEN PII OR CREDENTIAL EXPOSURE.
 */
@Service
public class AiObservabilityService {

    private static final Logger log = LoggerFactory.getLogger(AiObservabilityService.class);

    private final DataSource dataSource;
    private final VisionTriageProperties visionProperties;
    private final AiCircuitBreaker circuitBreaker;
    private final ComplaintRepository complaintRepository;

    @Autowired
    public AiObservabilityService(
            @Autowired(required = false) DataSource dataSource,
            @Autowired(required = false) VisionTriageProperties visionProperties,
            @Autowired(required = false) AiCircuitBreaker circuitBreaker,
            @Autowired(required = false) ComplaintRepository complaintRepository) {
        this.dataSource = dataSource;
        this.visionProperties = visionProperties;
        this.circuitBreaker = circuitBreaker;
        this.complaintRepository = complaintRepository;
    }

    public Map<String, Object> collectMetrics() {
        Map<String, Object> metrics = new HashMap<>();
        List<String> anomalies = new ArrayList<>();
        String overallHealth = "HEALTHY";

        metrics.put("timestamp", OffsetDateTime.now().toString());

        // 1. HikariCP Connection Pool Observability
        Map<String, Object> dbPoolMetrics = collectDatabasePoolMetrics(anomalies);
        metrics.put("databasePool", dbPoolMetrics);

        // 2. AI Reliability & Circuit Breaker Observability
        Map<String, Object> aiReliabilityMetrics = collectAiReliabilityMetrics(anomalies);
        metrics.put("aiReliability", aiReliabilityMetrics);

        // 3. AI Queue & Task Processing Observability
        Map<String, Object> aiQueueMetrics = collectAiQueueMetrics(anomalies);
        metrics.put("aiQueue", aiQueueMetrics);

        // 4. System Runtime & Memory Observability
        Map<String, Object> systemMetrics = collectSystemRuntimeMetrics(anomalies);
        metrics.put("systemRuntime", systemMetrics);

        // 5. Evaluate Overall System Health
        if (anomalies.contains("CIRCUIT_BREAKER_TRIPPED") ||
            anomalies.contains("DB_POOL_EXHAUSTED") ||
            anomalies.contains("CRITICAL_MEMORY_PRESSURE")) {
            overallHealth = "CRITICAL";
        } else if (!anomalies.isEmpty()) {
            overallHealth = "DEGRADED";
        }

        metrics.put("overallSystemHealth", overallHealth);
        metrics.put("anomalies", anomalies);

        return metrics;
    }

    private Map<String, Object> collectDatabasePoolMetrics(List<String> anomalies) {
        Map<String, Object> dbMetrics = new HashMap<>();
        int active = 0;
        int idle = 0;
        int total = 0;
        int waiting = 0;
        int max = 10;
        double utilization = 0.0;

        if (dataSource != null) {
            HikariDataSource hikariDs = null;
            if (dataSource instanceof HikariDataSource) {
                hikariDs = (HikariDataSource) dataSource;
            } else {
                try {
                    if (dataSource.isWrapperFor(HikariDataSource.class)) {
                        hikariDs = dataSource.unwrap(HikariDataSource.class);
                    }
                } catch (Exception ignored) {
                }
            }

            if (hikariDs != null) {
                max = hikariDs.getMaximumPoolSize();
                HikariPoolMXBean poolMx = hikariDs.getHikariPoolMXBean();
                if (poolMx != null) {
                    active = poolMx.getActiveConnections();
                    idle = poolMx.getIdleConnections();
                    total = poolMx.getTotalConnections();
                    waiting = poolMx.getThreadsAwaitingConnection();
                }
            }
        }

        if (max > 0) {
            utilization = Math.round(((double) active / max) * 1000.0) / 10.0;
        }

        dbMetrics.put("activeConnections", active);
        dbMetrics.put("idleConnections", idle);
        dbMetrics.put("totalConnections", total);
        dbMetrics.put("threadsAwaitingConnection", waiting);
        dbMetrics.put("maximumPoolSize", max);
        dbMetrics.put("poolUtilizationPercent", utilization);

        // Anomaly checks
        if (waiting > 0 || (max > 0 && active >= max)) {
            anomalies.add("DB_POOL_EXHAUSTED");
        } else if (utilization >= 85.0) {
            anomalies.add("DB_POOL_NEAR_EXHAUSTION");
        }

        return dbMetrics;
    }

    private Map<String, Object> collectAiReliabilityMetrics(List<String> anomalies) {
        Map<String, Object> aiMetrics = new HashMap<>();
        String cbState = "STANDBY";
        int consecutiveFailures = 0;

        if (circuitBreaker != null) {
            cbState = circuitBreaker.getState().name();
            consecutiveFailures = circuitBreaker.getConsecutiveFailures();
            if (circuitBreaker.getState() == AiCircuitBreaker.State.OPEN) {
                anomalies.add("CIRCUIT_BREAKER_TRIPPED");
            } else if (circuitBreaker.getState() == AiCircuitBreaker.State.HALF_OPEN) {
                anomalies.add("CIRCUIT_BREAKER_RECOVERING");
            }
        }
        aiMetrics.put("circuitBreakerState", cbState);
        aiMetrics.put("consecutiveFailures", consecutiveFailures);

        int dailyCap = 200;
        int userMinuteCap = 5;
        long timeoutMs = 6000L;
        String provider = "none";

        if (visionProperties != null) {
            dailyCap = visionProperties.getDailyCap();
            userMinuteCap = visionProperties.getUserMinuteCapacity();
            timeoutMs = visionProperties.getTimeoutMs();
            provider = visionProperties.getProvider() != null ? visionProperties.getProvider() : "google";
        }
        aiMetrics.put("dailyCap", dailyCap);
        aiMetrics.put("userMinuteCapacity", userMinuteCap);
        aiMetrics.put("timeoutMs", timeoutMs);
        aiMetrics.put("activeProvider", provider);

        long consumedToday = 0;
        if (complaintRepository != null) {
            try {
                OffsetDateTime startOfDay = OffsetDateTime.now().truncatedTo(ChronoUnit.DAYS);
                consumedToday = complaintRepository.countDailyVisionInvocations(startOfDay);
            } catch (Exception e) {
                log.warn("Could not query daily vision invocations: {}", e.getMessage());
            }
        }
        long remainingToday = Math.max(0, dailyCap - consumedToday);
        aiMetrics.put("consumedToday", consumedToday);
        aiMetrics.put("remainingToday", remainingToday);

        if (dailyCap > 0) {
            if (consumedToday >= dailyCap) {
                anomalies.add("QUOTA_EXHAUSTED");
            } else if (consumedToday >= (long)(dailyCap * 0.90)) {
                anomalies.add("QUOTA_NEAR_EXHAUSTION");
            }
        }

        return aiMetrics;
    }

    private Map<String, Object> collectAiQueueMetrics(List<String> anomalies) {
        Map<String, Object> queueMetrics = new HashMap<>();
        long notRun = 0;
        long running = 0;
        long ok = 0;
        long failed = 0;
        long skipped = 0;
        long stuck = 0;

        if (complaintRepository != null) {
            try {
                notRun = complaintRepository.countByVisionStatus("NOT_RUN");
                running = complaintRepository.countByVisionStatus("RUNNING");
                ok = complaintRepository.countByVisionStatus("OK");
                failed = complaintRepository.countByVisionStatus("FAILED");
                skipped = complaintRepository.countByVisionStatus("SKIPPED");
                OffsetDateTime stuckThreshold = OffsetDateTime.now().minusMinutes(5);
                stuck = complaintRepository.countStuckRunningRows(stuckThreshold);
            } catch (Exception e) {
                log.warn("Could not query AI queue status counts: {}", e.getMessage());
            }
        }

        queueMetrics.put("notRunCount", notRun);
        queueMetrics.put("runningCount", running);
        queueMetrics.put("okCount", ok);
        queueMetrics.put("failedCount", failed);
        queueMetrics.put("skippedCount", skipped);
        queueMetrics.put("stuckCount", stuck);

        long totalProcessed = ok + failed;
        if (totalProcessed >= 10) {
            double failureRate = (double) failed / totalProcessed;
            queueMetrics.put("failureRatePercent", Math.round(failureRate * 1000.0) / 10.0);
            if (failureRate >= 0.35) {
                anomalies.add("HIGH_AI_FAILURE_RATE");
            }
        } else {
            queueMetrics.put("failureRatePercent", 0.0);
        }

        if (stuck > 0) {
            anomalies.add("STUCK_AI_TASKS_DETECTED");
        }

        return queueMetrics;
    }

    private Map<String, Object> collectSystemRuntimeMetrics(List<String> anomalies) {
        Runtime runtime = Runtime.getRuntime();
        Map<String, Object> systemMetrics = new HashMap<>();

        long freeMb = runtime.freeMemory() / (1024 * 1024);
        long totalMb = runtime.totalMemory() / (1024 * 1024);
        long maxMb = runtime.maxMemory() / (1024 * 1024);
        long usedMb = totalMb - freeMb;

        double usedPercent = 0.0;
        if (maxMb > 0) {
            usedPercent = Math.round(((double) usedMb / maxMb) * 1000.0) / 10.0;
        }

        systemMetrics.put("availableProcessors", runtime.availableProcessors());
        systemMetrics.put("freeMemoryMb", freeMb);
        systemMetrics.put("totalMemoryMb", totalMb);
        systemMetrics.put("maxMemoryMb", maxMb);
        systemMetrics.put("usedMemoryMb", usedMb);
        systemMetrics.put("memoryUsedPercent", usedPercent);

        if (usedPercent >= 92.0) {
            anomalies.add("CRITICAL_MEMORY_PRESSURE");
        } else if (usedPercent >= 85.0) {
            anomalies.add("HIGH_MEMORY_PRESSURE");
        }

        return systemMetrics;
    }
}
