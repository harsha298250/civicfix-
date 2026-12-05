package com.civicfix.ai;

import com.civicfix.ai.dto.SuggestCategoryResponse;
import com.civicfix.ai.triage.DeterministicTriageEngine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CitizenWorkflowSuggestionTest {

    @Test
    void irrelevantTextProducesUnconfidentNullCategory() {
        AiTriageService service = new AiTriageService(
                new DeterministicTriageEngine(),
                null
        );

        SuggestCategoryResponse response = service.suggestCategory("meow", "en");
        assertNotNull(response);
        assertFalse(Boolean.TRUE.equals(response.getIsConfident()));
        assertNull(response.getCategory());
        assertNull(response.getConfidence());
    }

    @Test
    void potholeTextProducesConfidentRoadsSuggestion() {
        AiTriageService service = new AiTriageService(
                new DeterministicTriageEngine(),
                null
        );

        SuggestCategoryResponse response = service.suggestCategory("There is a large pothole near the bus stop.", "en");
        assertNotNull(response);
        assertTrue(Boolean.TRUE.equals(response.getIsConfident()));
        assertEquals("ROADS", response.getCategory());
        assertNotNull(response.getConfidence());
        assertTrue(response.getConfidence() >= 60.0);
    }
}
