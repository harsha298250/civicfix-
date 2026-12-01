package com.civicfix.ai.triage;

import com.civicfix.ai.dto.AiTriageResult;
import com.civicfix.complaint.ComplaintPriority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Phase 5 Stage C: Dual-Tier Complaint Triage & Priority Recommendation Tests")
class AiStageCTriageTest {

    private DeterministicTriageEngine triageEngine;

    @BeforeEach
    void setUp() {
        triageEngine = new DeterministicTriageEngine();
    }

    @Test
    @DisplayName("Classification: Correctly classifies English, Tamil script, and Tamil transliterations")
    void testClassificationMultiLingual() {
        // 1. English road defect
        AiTriageResult res1 = triageEngine.evaluate("Big pothole on Main Road", "Cars getting stuck in crater", null, null);
        assertEquals(CivicLexicon.CAT_ROADS, res1.getDetectedCategory());

        // 2. Tamil script water leakage
        AiTriageResult res2 = triageEngine.evaluate("குடிநீர் குழாய் உடைப்பு", "தெருவில் தண்ணீர் பெருக்கெடுத்து ஓடுகிறது", null, null);
        assertEquals(CivicLexicon.CAT_WATER, res2.getDetectedCategory());

        // 3. Tamil transliteration streetlight
        AiTriageResult res3 = triageEngine.evaluate("theru vilakku eriyavillai", "street is completely dark", null, null);
        assertEquals(CivicLexicon.CAT_STREET_LIGHT, res3.getDetectedCategory());
    }

    @Test
    @DisplayName("Hazard Evaluation: Recommends CRITICAL priority for life-safety hazards with transparent reasoning")
    void testCriticalHazardScoring() {
        // Exposed live electric wire
        AiTriageResult res = triageEngine.evaluate("Snapped wire on street", "Live wire sparking near school gate, danger of electric shock", null, null);
        assertEquals(ComplaintPriority.CRITICAL, res.getRecommendedPriority());
        assertNotNull(res.getHazardScore());
        assertTrue(res.getExplanation().contains("Live / exposed electrical wiring"));

        // Open manhole
        AiTriageResult resManhole = triageEngine.evaluate("Missing cover", "Open manhole in pedestrian walkway", null, null);
        assertEquals(ComplaintPriority.CRITICAL, resManhole.getRecommendedPriority());
        assertNotNull(resManhole.getHazardScore());
    }

    @Test
    @DisplayName("Typo Tolerance: Handles common misspellings via bounded Levenshtein matching")
    void testTypoTolerance() {
        // "potholl" or "garbag"
        AiTriageResult res = triageEngine.evaluate("Deep potholl on corner", "Tire damaged", null, null);
        assertEquals(CivicLexicon.CAT_ROADS, res.getDetectedCategory());
    }
}
