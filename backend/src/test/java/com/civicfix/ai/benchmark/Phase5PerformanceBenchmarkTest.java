package com.civicfix.ai.benchmark;

import com.civicfix.ai.dto.AiTriageResult;
import com.civicfix.ai.dto.DuplicateCandidate;
import com.civicfix.ai.duplicate.DuplicateDetectionEngine;
import com.civicfix.ai.triage.CivicLexicon;
import com.civicfix.ai.triage.DeterministicTriageEngine;
import com.civicfix.ai.vision.VisionOutputParser;
import com.civicfix.ai.vision.VisionTriageOutput;
import com.civicfix.complaint.Complaint;
import com.civicfix.complaint.ComplaintPriority;
import com.civicfix.complaint.ComplaintRepository;
import com.civicfix.complaint.ComplaintStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNotNull;

@DisplayName("Phase 5: Reproducible Local In-Memory Performance Benchmark")
public class Phase5PerformanceBenchmarkTest {

    private static final int WARMUP_ITERATIONS = 1000;
    private static final int MEASURE_ITERATIONS = 10000;

    @Test
    void runDeterministicTriageBenchmark() {
        DeterministicTriageEngine engine = new DeterministicTriageEngine();
        String[][] testInputs = {
                {"Pothole on road", "Large crater on Anna Salai causing heavy vehicle traffic disruption"},
                {"குடிநீர் குழாய் உடைப்பு", "தெருவில் தண்ணீர் பெருக்கெடுத்து ஓடுகிறது உடனடியாக சரிசெய்யவும்"},
                {"theru vilakku eriyavillai", "street is completely dark near the playground"},
                {"Streetlight broken", "Streetlight broken and sparking in residential colony near park"}
        };

        // Warmup
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            for (String[] input : testInputs) {
                engine.evaluate(input[0], input[1], null, null);
            }
        }

        // Measurement
        long[] durationsNano = new long[MEASURE_ITERATIONS];
        for (int i = 0; i < MEASURE_ITERATIONS; i++) {
            String[] input = testInputs[i % testInputs.length];
            long start = System.nanoTime();
            AiTriageResult res = engine.evaluate(input[0], input[1], null, null);
            durationsNano[i] = System.nanoTime() - start;
            assertNotNull(res);
        }

        printBenchmarkStats("Deterministic Multilingual Triage", durationsNano);
    }

    @Test
    void runDuplicateDetectionBenchmark() {
        final AtomicReference<List<Complaint>> candidateStore = new AtomicReference<>(Collections.emptyList());

        ComplaintRepository mockRepo = (ComplaintRepository) Proxy.newProxyInstance(
                ComplaintRepository.class.getClassLoader(),
                new Class<?>[]{ComplaintRepository.class},
                (proxy, method, args) -> {
                    if ("findActiveComplaintsInSpatialBounds".equals(method.getName())) {
                        return candidateStore.get();
                    }
                    return Collections.emptyList();
                }
        );

        DuplicateDetectionEngine engine = new DuplicateDetectionEngine(mockRepo);

        UUID targetId = UUID.randomUUID();
        BigDecimal targetLat = BigDecimal.valueOf(13.0827);
        BigDecimal targetLng = BigDecimal.valueOf(80.2707);

        List<Complaint> candidates = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            Complaint c = new Complaint();
            c.setId(UUID.randomUUID());
            c.setLatitude(BigDecimal.valueOf(13.0827 + (i * 0.0001)));
            c.setLongitude(BigDecimal.valueOf(80.2707 + (i * 0.0001)));
            c.setCategory(i % 2 == 0 ? "ROADS" : "LIGHTING");
            c.setDescription(i % 2 == 0 ? "Severe pothole and crater on road" : "Street light pole bent");
            c.setStatus(ComplaintStatus.SUBMITTED);
            candidates.add(c);
        }
        candidateStore.set(candidates);

        // Warmup
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            engine.findCandidates(targetId, targetLat, targetLng, "ROADS", "Deep pothole on road", "Ward 10", "ZONE_05");
        }

        // Measurement
        long[] durationsNano = new long[MEASURE_ITERATIONS];
        for (int i = 0; i < MEASURE_ITERATIONS; i++) {
            long start = System.nanoTime();
            List<DuplicateCandidate> results = engine.findCandidates(
                    targetId, targetLat, targetLng, "ROADS", "Deep pothole on road", "Ward 10", "ZONE_05"
            );
            durationsNano[i] = System.nanoTime() - start;
            assertNotNull(results);
        }

        printBenchmarkStats("Duplicate Detection Spatial-Lexical Search (50 candidates)", durationsNano);
    }

    @Test
    void runVisionOutputParserBenchmark() throws Exception {
        String validJson = "{\n" +
                "  \"category\": \"ROADS\",\n" +
                "  \"severity\": 4,\n" +
                "  \"confidence\": 0.94,\n" +
                "  \"reason\": \"Substantial pothole observed in asphalt surface\"\n" +
                "}";

        // Warmup
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            VisionOutputParser.parseAndValidate(validJson);
        }

        // Measurement
        long[] durationsNano = new long[MEASURE_ITERATIONS];
        for (int i = 0; i < MEASURE_ITERATIONS; i++) {
            long start = System.nanoTime();
            VisionTriageOutput res = VisionOutputParser.parseAndValidate(validJson);
            durationsNano[i] = System.nanoTime() - start;
            assertNotNull(res);
        }

        printBenchmarkStats("Vision Output Parser Schema Validation", durationsNano);
    }

    private void printBenchmarkStats(String benchmarkName, long[] durationsNano) {
        Arrays.sort(durationsNano);
        long sum = 0;
        for (long d : durationsNano) sum += d;
        double meanUs = (sum / (double) durationsNano.length) / 1000.0;
        double medianUs = durationsNano[durationsNano.length / 2] / 1000.0;
        double p95Us = durationsNano[(int) (durationsNano.length * 0.95)] / 1000.0;
        double p99Us = durationsNano[(int) (durationsNano.length * 0.99)] / 1000.0;
        double minUs = durationsNano[0] / 1000.0;
        double maxUs = durationsNano[durationsNano.length - 1] / 1000.0;

        System.out.printf("BENCHMARK_RESULT: [%s] N=%d | Mean=%.3f us (%.4f ms) | Median=%.3f us | p95=%.3f us | p99=%.3f us | Min=%.3f us | Max=%.3f us%n",
                benchmarkName, durationsNano.length, meanUs, meanUs / 1000.0, medianUs, p95Us, p99Us, minUs, maxUs);
    }
}
