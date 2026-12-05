package com.civicfix.security;

import com.civicfix.officer.OfficerDirectoryController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Post-Deployment Remediation — Role Isolation & Directory Security Tests")
class PostDeploymentRemediationTest {

    @Test
    @DisplayName("Issue D: OfficerDirectoryController restricts /api/officer/workers to OFFICER, SUPERVISOR, and ADMIN")
    void testOfficerDirectoryControllerPreAuthorize() {
        PreAuthorize ann = OfficerDirectoryController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(ann, "OfficerDirectoryController must enforce @PreAuthorize");
        assertTrue(ann.value().contains("OFFICER"));
        assertTrue(ann.value().contains("SUPERVISOR"));
        assertTrue(ann.value().contains("ADMIN"));
        assertFalse(ann.value().contains("CITIZEN"));
        assertFalse(ann.value().contains("WORKER"));
    }
}
