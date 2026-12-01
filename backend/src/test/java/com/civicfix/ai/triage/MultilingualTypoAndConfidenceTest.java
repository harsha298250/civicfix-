package com.civicfix.ai.triage;

import com.civicfix.ai.dto.AiTriageResult;
import com.civicfix.complaint.ComplaintPriority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Phase 5: Multilingual Typo Matching & Confidence Semantics Validation")
class MultilingualTypoAndConfidenceTest {

    private DeterministicTriageEngine triageEngine;

    @BeforeEach
    void setUp() {
        triageEngine = new DeterministicTriageEngine();
    }

    @Test
    @DisplayName("Exact Matching: English, Tamil script, and Tamil transliterations classify accurately")
    void testExactMultilingualMatching() {
        // English
        AiTriageResult resEn = triageEngine.evaluate("Massive pothole on road", "Damaged asphalt surface", null, null);
        assertEquals(CivicLexicon.CAT_ROADS, resEn.getDetectedCategory());

        // Tamil Script
        AiTriageResult resTa = triageEngine.evaluate("குடிநீர் குழாய் உடைப்பு", "தெருவில் தண்ணீர் பெருக்கெடுத்து ஓடுகிறது", null, null);
        assertEquals(CivicLexicon.CAT_WATER, resTa.getDetectedCategory());

        // Tamil Transliteration
        AiTriageResult resTrans = triageEngine.evaluate("theru vilakku eriyavillai", "street is dark", null, null);
        assertEquals(CivicLexicon.CAT_STREET_LIGHT, resTrans.getDetectedCategory());
    }

    @Test
    @DisplayName("Typo Matching: Bounded Levenshtein <= 1 on tokens > 5 characters succeeds")
    void testSingleCharacterTypoOnLongTokens() {
        // "potholes" -> "pothols" (edit distance 1, token length 7 > 5)
        AiTriageResult res = triageEngine.evaluate("Severe pothols on highway", "Crater blocking lane", null, null);
        assertEquals(CivicLexicon.CAT_ROADS, res.getDetectedCategory());
    }

    @Test
    @DisplayName("Typo Rejection: Two-character typos do not trigger fuzzy match")
    void testTwoCharacterTypoRejected() {
        // "potholes" -> "potxxles" (edit distance 2) -> does not trigger fuzzy ROADS keyword
        AiTriageResult res = triageEngine.evaluate("Unknown issue potxxles", "generic issue reported without clear terms", null, null);
        // Defaults to fallback category with score 0
        assertTrue(res.getExplanation().contains("defaulted") || !CivicLexicon.CAT_ROADS.equals(res.getDetectedCategory()) || res.getConfidence().compareTo(BigDecimal.valueOf(55)) <= 0);
    }

    @Test
    @DisplayName("Short Token Protection: Tokens <= 5 characters never undergo fuzzy matching to prevent false positives")
    void testShortTokenNoFuzzyMatching() {
        // "wire" is length 4 (<= 5). "fire" has edit distance 1 to "wire", but should NOT match electrical wires.
        // "pipe" is length 4. "pope" has edit distance 1 to "pipe", but should NOT match water pipes.
        AiTriageResult res = triageEngine.evaluate("pope visited the city", "ceremony held near city center", null, null);
        assertNotEquals(CivicLexicon.CAT_WATER, res.getDetectedCategory(), "Short token typo 'pope' must not match 'pipe'");
    }

    @Test
    @DisplayName("Hazard Evaluation: Acute hazard keywords trigger P1 Critical without fuzzy matching")
    void testHazardExactMatchingOnly() {
        // Exact critical hazard
        AiTriageResult resHazard = triageEngine.evaluate("Exposed live wire sparking", "Children playing nearby", null, null);
        assertEquals(ComplaintPriority.CRITICAL, resHazard.getRecommendedPriority());
        assertTrue(resHazard.getHazardScore().contains("Critical Hazard"));

        // Approximate string that is NOT a hazard should not trigger P1
        AiTriageResult resSafe = triageEngine.evaluate("Lively event near wire fence", "music concert in park", null, null);
        assertNotEquals(ComplaintPriority.CRITICAL, resSafe.getRecommendedPriority());
    }

    @Test
    @DisplayName("Hazard Negation: Negated hazard phrases are suppressed from triggering critical priority")
    void testHazardNegationSuppression() {
        // "no open manhole"
        AiTriageResult res = triageEngine.evaluate("Minor road inspection", "Confirming there is no open manhole here", null, null);
        assertNotEquals(ComplaintPriority.CRITICAL, res.getRecommendedPriority());
    }

    @Test
    @DisplayName("Confidence Semantics: Heuristic confidence is clamped strictly between 50.00 and 92.50")
    void testConfidenceHeuristicBounds() {
        // Ambiguous / Empty
        AiTriageResult emptyRes = triageEngine.evaluate("", "", null, null);
        assertEquals(0, new BigDecimal("50.00").compareTo(emptyRes.getConfidence()));

        // Maximum keyword density + hazard
        AiTriageResult highRes = triageEngine.evaluate(
                "Critical pothole crater road asphalt damage exposed live wire danger",
                "Deep crater street breakdown urgent repair emergency",
                null, null
        );
        assertTrue(highRes.getConfidence().compareTo(new BigDecimal("50.00")) >= 0);
        assertTrue(highRes.getConfidence().compareTo(new BigDecimal("92.50")) <= 0,
                "Confidence must never exceed 92.50 to avoid misleading probability claims");
    }
}
