package com.civicfix.health;

import com.civicfix.ai.vision.AiCircuitBreaker;
import com.civicfix.ai.vision.VisionTriageProperties;
import com.civicfix.complaint.ComplaintRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

public class AiObservabilityTest {

    private ComplaintRepository createMockRepo(
            long dailyInvocations,
            long notRun,
            long running,
            long ok,
            long failed,
            long skipped,
            long stuck) {
        return (ComplaintRepository) Proxy.newProxyInstance(
                ComplaintRepository.class.getClassLoader(),
                new Class<?>[]{ComplaintRepository.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("countDailyVisionInvocations".equals(name)) {
                        return dailyInvocations;
                    }
                    if ("countByVisionStatus".equals(name)) {
                        if (args != null && args.length > 0) {
                            String status = String.valueOf(args[0]);
                            return switch (status) {
                                case "NOT_RUN" -> notRun;
                                case "RUNNING" -> running;
                                case "OK" -> ok;
                                case "FAILED" -> failed;
                                case "SKIPPED" -> skipped;
                                default -> 0L;
                            };
                        }
                        return 0L;
                    }
                    if ("countStuckRunningRows".equals(name)) {
                        return stuck;
                    }
                    return null;
                }
        );
    }

    @Test
    @DisplayName("Stage E: Healthy system returns HEALTHY status and zero anomalies")
    void testHealthySystemMetrics() {
        VisionTriageProperties properties = new VisionTriageProperties();
        properties.setDailyCap(200);
        properties.setUserMinuteCapacity(5);
        properties.setTimeoutMs(6000);
        properties.setProvider("google");

        AiCircuitBreaker cb = new AiCircuitBreaker();
        ComplaintRepository repo = createMockRepo(25L, 5L, 1L, 24L, 1L, 0L, 0L);

        AiObservabilityService service = new AiObservabilityService(null, properties, cb, repo);
        Map<String, Object> metrics = service.collectMetrics();

        assertNotNull(metrics);
        assertEquals("HEALTHY", metrics.get("overallSystemHealth"));
        @SuppressWarnings("unchecked")
        List<String> anomalies = (List<String>) metrics.get("anomalies");
        assertTrue(anomalies.isEmpty());

        @SuppressWarnings("unchecked")
        Map<String, Object> aiReliability = (Map<String, Object>) metrics.get("aiReliability");
        assertEquals("CLOSED", aiReliability.get("circuitBreakerState"));
        assertEquals(200, aiReliability.get("dailyCap"));
        assertEquals(25L, aiReliability.get("consumedToday"));
        assertEquals(175L, aiReliability.get("remainingToday"));

        @SuppressWarnings("unchecked")
        Map<String, Object> aiQueue = (Map<String, Object>) metrics.get("aiQueue");
        assertEquals(5L, aiQueue.get("notRunCount"));
        assertEquals(1L, aiQueue.get("runningCount"));
        assertEquals(24L, aiQueue.get("okCount"));
        assertEquals(1L, aiQueue.get("failedCount"));
        assertEquals(0L, aiQueue.get("stuckCount"));

        // Verify zero citizen PII or credentials
        assertFalse(metrics.containsKey("password"));
        assertFalse(metrics.containsKey("apiKey"));
        assertFalse(metrics.containsKey("googleApiKey"));
        assertFalse(metrics.containsKey("citizenName"));
        assertFalse(metrics.containsKey("citizenPhone"));
        assertFalse(metrics.containsKey("citizenEmail"));
    }

    @Test
    @DisplayName("Stage E: Circuit breaker tripped triggers CRITICAL health and anomaly flag")
    void testCircuitBreakerTrippedAnomaly() {
        VisionTriageProperties properties = new VisionTriageProperties();
        properties.setDailyCap(200);

        AiCircuitBreaker cb = new AiCircuitBreaker();
        cb.recordFailure(new RuntimeException("Remote timeout"));
        cb.recordFailure(new RuntimeException("Remote timeout"));
        cb.recordFailure(new RuntimeException("Remote timeout")); // trips to OPEN

        ComplaintRepository repo = createMockRepo(10L, 0L, 0L, 10L, 3L, 0L, 0L);
        AiObservabilityService service = new AiObservabilityService(null, properties, cb, repo);
        Map<String, Object> metrics = service.collectMetrics();

        assertEquals("CRITICAL", metrics.get("overallSystemHealth"));
        @SuppressWarnings("unchecked")
        List<String> anomalies = (List<String>) metrics.get("anomalies");
        assertTrue(anomalies.contains("CIRCUIT_BREAKER_TRIPPED"));
    }

    @Test
    @DisplayName("Stage E: Quota near exhaustion and stuck tasks trigger DEGRADED health")
    void testQuotaAndStuckTaskAnomalies() {
        VisionTriageProperties properties = new VisionTriageProperties();
        properties.setDailyCap(200);

        AiCircuitBreaker cb = new AiCircuitBreaker();
        ComplaintRepository repo = createMockRepo(185L, 2L, 2L, 180L, 5L, 0L, 2L);

        AiObservabilityService service = new AiObservabilityService(null, properties, cb, repo);
        Map<String, Object> metrics = service.collectMetrics();

        assertEquals("DEGRADED", metrics.get("overallSystemHealth"));
        @SuppressWarnings("unchecked")
        List<String> anomalies = (List<String>) metrics.get("anomalies");
        assertTrue(anomalies.contains("QUOTA_NEAR_EXHAUSTION"));
        assertTrue(anomalies.contains("STUCK_AI_TASKS_DETECTED"));
    }

    @Test
    @DisplayName("Stage E: High AI failure rate triggers anomaly when threshold exceeded")
    void testHighAiFailureRateAnomaly() {
        VisionTriageProperties properties = new VisionTriageProperties();
        properties.setDailyCap(200);

        AiCircuitBreaker cb = new AiCircuitBreaker();
        ComplaintRepository repo = createMockRepo(20L, 0L, 0L, 10L, 10L, 0L, 0L); // 50% failure rate (> 35%)

        AiObservabilityService service = new AiObservabilityService(null, properties, cb, repo);
        Map<String, Object> metrics = service.collectMetrics();

        assertEquals("DEGRADED", metrics.get("overallSystemHealth"));
        @SuppressWarnings("unchecked")
        List<String> anomalies = (List<String>) metrics.get("anomalies");
        assertTrue(anomalies.contains("HIGH_AI_FAILURE_RATE"));
    }
}
