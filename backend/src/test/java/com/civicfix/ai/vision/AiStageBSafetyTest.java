package com.civicfix.ai.vision;

import com.civicfix.complaint.Complaint;
import com.civicfix.complaint.ComplaintPhoto;
import com.civicfix.complaint.ComplaintPhotoRepository;
import com.civicfix.complaint.ComplaintRepository;
import com.civicfix.security.ratelimit.RateLimiterService;
import com.civicfix.storage.StorageService;
import io.github.bucket4j.ConsumptionProbe;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.SyncTaskExecutor;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Phase 5 Stage B: AI Safety, Rate Limiting & Quota Management Tests")
class AiStageBSafetyTest {

    private ComplaintRepository complaintRepository;
    private ComplaintPhotoRepository complaintPhotoRepository;
    private StorageService storageService;
    private RateLimiterService rateLimiterService;
    private boolean rejectRateLimit = false;
    private VisionTriageProperties properties;
    private FakeHttpClient fakeGeminiClient;
    private FakeHttpClient fakeXaiClient;
    private GeminiVisionTriageProvider geminiProvider;
    private XaiVisionTriageProvider xaiProvider;
    private AiCircuitBreaker circuitBreaker;
    private VisionTriageAsyncService asyncService;

    private Complaint complaint;
    private List<ComplaintPhoto> photosList;
    private long dailyVisionCount = 0;
    private String lastUpdatedStatus;
    private String lastUpdatedReason;

    @BeforeEach
    void setUp() {
        rejectRateLimit = false;
        dailyVisionCount = 0;
        lastUpdatedStatus = null;
        lastUpdatedReason = null;
        photosList = new ArrayList<>();

        complaintRepository = (ComplaintRepository) Proxy.newProxyInstance(
                ComplaintRepository.class.getClassLoader(),
                new Class<?>[]{ComplaintRepository.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("findById".equals(name)) {
                        return Optional.ofNullable(complaint);
                    }
                    if ("claimForVisionTriage".equals(name)) {
                        return 1;
                    }
                    if ("countDailyVisionInvocations".equals(name)) {
                        return dailyVisionCount;
                    }
                    if ("updateVisionStatus".equals(name)) {
                        lastUpdatedStatus = (String) args[1];
                        lastUpdatedReason = (String) args[2];
                        return 1;
                    }
                    return null;
                }
        );

        complaintPhotoRepository = (ComplaintPhotoRepository) Proxy.newProxyInstance(
                ComplaintPhotoRepository.class.getClassLoader(),
                new Class<?>[]{ComplaintPhotoRepository.class},
                (proxy, method, args) -> {
                    if ("findByComplaintIdOrderByCreatedAtAsc".equals(method.getName())) {
                        return photosList;
                    }
                    return Collections.emptyList();
                }
        );

        storageService = (StorageService) Proxy.newProxyInstance(
                StorageService.class.getClassLoader(),
                new Class<?>[]{StorageService.class},
                (proxy, method, args) -> null
        );

        rateLimiterService = new RateLimiterService() {
            @Override
            public ConsumptionProbe tryConsume(String key, long capacity, Duration duration) {
                if (rejectRateLimit) {
                    return ConsumptionProbe.rejected(0, 1000L, 1000L);
                }
                return super.tryConsume(key, capacity, duration);
            }
        };

        properties = new VisionTriageProperties();
        properties.setEnabled(true);
        properties.setDailyCap(200);
        properties.setGoogleApiKey("test-api-key");
        properties.setProvider("gemini");

        fakeGeminiClient = new FakeHttpClient();
        fakeXaiClient = new FakeHttpClient();
        geminiProvider = new GeminiVisionTriageProvider(properties, fakeGeminiClient);
        xaiProvider = new XaiVisionTriageProvider(properties, fakeXaiClient);

        circuitBreaker = new AiCircuitBreaker();

        asyncService = new VisionTriageAsyncService(
                complaintRepository,
                complaintPhotoRepository,
                storageService,
                rateLimiterService,
                properties,
                geminiProvider,
                xaiProvider,
                new SyncTaskExecutor(),
                circuitBreaker
        );
    }

    @Test
    @DisplayName("Circuit Breaker: Trips OPEN after 3 consecutive failures and suppresses outbound calls")
    void testCircuitBreakerTripsOpenAfterThreshold() {
        assertEquals(AiCircuitBreaker.State.CLOSED, circuitBreaker.getState());

        circuitBreaker.recordFailure(new RuntimeException("Simulated HTTP 503"));
        circuitBreaker.recordFailure(new RuntimeException("Simulated HTTP 503"));
        assertEquals(AiCircuitBreaker.State.CLOSED, circuitBreaker.getState());

        circuitBreaker.recordFailure(new RuntimeException("Simulated HTTP 503"));
        assertEquals(AiCircuitBreaker.State.OPEN, circuitBreaker.getState());
        assertFalse(circuitBreaker.allowExecution(), "Circuit breaker must prevent executions when OPEN");

        // Verify successful call resets breaker
        circuitBreaker.recordSuccess();
        assertEquals(AiCircuitBreaker.State.CLOSED, circuitBreaker.getState());
        assertTrue(circuitBreaker.allowExecution());
    }

    @Test
    @DisplayName("Daily Quota Cap: Skips vision triage when daily invocation ceiling is reached")
    void testDailyQuotaExhaustion() {
        UUID complaintId = UUID.randomUUID();
        UUID citizenId = UUID.randomUUID();

        complaint = new Complaint();
        complaint.setId(complaintId);
        complaint.setVisionConsent(true);

        ComplaintPhoto photo = new ComplaintPhoto();
        photo.setFileName("pothole.jpg");
        photo.setPhotoUrl("http://storage/pothole.jpg");
        photo.setContentType("image/jpeg");
        photo.setFileSize(1024L);
        photosList.add(photo);

        // Daily count >= 200
        dailyVisionCount = 200L;

        asyncService.processVisionTriage(complaintId, citizenId);

        // Verify complaint marked SKIPPED with Daily cap reached reason
        assertEquals("SKIPPED", lastUpdatedStatus);
        assertNotNull(lastUpdatedReason);
        assertTrue(lastUpdatedReason.contains("Daily vision triage cap"), "Reason must mention daily cap: " + lastUpdatedReason);
        assertNull(fakeGeminiClient.lastRequest, "No outbound network call to Gemini should be made");
    }

    @Test
    @DisplayName("Rate Limiter: Skips vision triage when per-user minute rate limit is exceeded")
    void testUserRateLimitExceeded() {
        UUID complaintId = UUID.randomUUID();
        UUID citizenId = UUID.randomUUID();

        complaint = new Complaint();
        complaint.setId(complaintId);
        complaint.setVisionConsent(true);

        ComplaintPhoto photo = new ComplaintPhoto();
        photo.setFileName("pothole.jpg");
        photo.setPhotoUrl("http://storage/pothole.jpg");
        photo.setContentType("image/jpeg");
        photo.setFileSize(1024L);
        photosList.add(photo);

        dailyVisionCount = 10L;
        rejectRateLimit = true;

        asyncService.processVisionTriage(complaintId, citizenId);

        // Verify complaint marked SKIPPED with User per-minute rate limit reason
        assertEquals("SKIPPED", lastUpdatedStatus);
        assertNotNull(lastUpdatedReason);
        assertTrue(lastUpdatedReason.contains("User per-minute vision rate limit exceeded"), "Reason must mention rate limit: " + lastUpdatedReason);
        assertNull(fakeGeminiClient.lastRequest, "No outbound network call to Gemini should be made");
    }
}
