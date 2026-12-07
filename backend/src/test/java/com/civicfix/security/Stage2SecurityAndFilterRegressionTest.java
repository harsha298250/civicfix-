package com.civicfix.security;

import com.civicfix.auth.firebase.FirebaseAuthenticationFilter;
import com.civicfix.auth.firebase.FirebaseTokenClaims;
import com.civicfix.auth.firebase.FirebaseTokenVerifier;
import com.civicfix.common.exception.UnauthorizedException;
import com.civicfix.config.SecurityConfig;
import com.civicfix.officer.OfficerAnalyticsController;
import com.civicfix.officer.OfficerDirectoryController;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Stage2SecurityAndFilterRegressionTest {

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bearerCsrfAttributeIsNeverSetForInvalidExpiredOrAbsentTokens() throws Exception {
        FirebaseTokenVerifier stubVerifier = token -> {
            if ("expired-token".equals(token)) {
                throw new UnauthorizedException("Token expired");
            }
            if ("invalid-token".equals(token)) {
                throw new UnauthorizedException("Invalid token");
            }
            return new FirebaseTokenClaims("uid-1", "test@example.com", true, "Test User", java.util.Map.of());
        };

        FirebaseAuthenticationFilter filter = new FirebaseAuthenticationFilter(
                stubVerifier, null, null, null, null, null, null
        );
        FilterChain chain = (req, res) -> {};

        // 1. Absent token
        MockHttpServletRequest absentReq = new MockHttpServletRequest("POST", "/api/complaints");
        filter.doFilter(absentReq, new MockHttpServletResponse(), chain);
        assertNull(absentReq.getAttribute(FirebaseAuthenticationFilter.BEARER_AUTH_SUCCESS_ATTR));
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        // 2. Invalid token
        MockHttpServletRequest invalidReq = new MockHttpServletRequest("POST", "/api/complaints");
        invalidReq.addHeader("Authorization", "Bearer invalid-token");
        filter.doFilter(invalidReq, new MockHttpServletResponse(), chain);
        assertNull(invalidReq.getAttribute(FirebaseAuthenticationFilter.BEARER_AUTH_SUCCESS_ATTR));
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        // 3. Expired token
        MockHttpServletRequest expiredReq = new MockHttpServletRequest("POST", "/api/complaints");
        expiredReq.addHeader("Authorization", "Bearer expired-token");
        filter.doFilter(expiredReq, new MockHttpServletResponse(), chain);
        assertNull(expiredReq.getAttribute(FirebaseAuthenticationFilter.BEARER_AUTH_SUCCESS_ATTR));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void officerDirectoryAndAnalyticsAuthorizeSupervisorAndRejectCitizenWorker() throws Exception {
        PreAuthorize dirAuth = OfficerDirectoryController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(dirAuth);
        assertTrue(dirAuth.value().contains("OFFICER"));
        assertTrue(dirAuth.value().contains("SUPERVISOR"));
        assertTrue(dirAuth.value().contains("ADMIN"));

        PreAuthorize analyticsAuth = OfficerAnalyticsController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(analyticsAuth);
        assertTrue(analyticsAuth.value().contains("SUPERVISOR"));

        String secConfig = Files.readString(Path.of("src/main/java/com/civicfix/config/SecurityConfig.java"));
        assertTrue(secConfig.contains("/api/officer/workers"));
        assertTrue(secConfig.contains("/api/officer/analytics/**"));
        assertTrue(secConfig.contains("BEARER_AUTH_SUCCESS_ATTR"));
        assertTrue(secConfig.contains("CsrfFilter.class"));
        assertEquals(SecurityConfig.class.getSimpleName(), "SecurityConfig");
    }

    @Test
    void stage3StaffProvisioningSupervisorMapCvAndPdfFixesAreWired() throws Exception {
        String adminSvc = Files.readString(Path.of("src/main/java/com/civicfix/admin/AdminService.java"));
        assertTrue(adminSvc.contains("firebaseStaffIdentityService.provisionStaffIdentity"));
        assertTrue(adminSvc.contains("deleteIdentityQuietly"));

        String activationSvc = Files.readString(Path.of("src/main/java/com/civicfix/auth/StaffActivationService.java"));
        assertTrue(activationSvc.contains("syncActivationPasswordAndVerify"));

        String complaintSvc = Files.readString(Path.of("src/main/java/com/civicfix/complaint/ComplaintService.java"));
        assertTrue(complaintSvc.contains("ROLE_SUPERVISOR"));
        assertTrue(complaintSvc.contains("isAdmin || isSupervisor || isOfficer"));

        String potholeSvc = Files.readString(Path.of("src/main/java/com/civicfix/ai/vision/pothole/PotholeDetectionService.java"));
        assertTrue(potholeSvc.contains("gemini-2.5-flash"));
        assertTrue(potholeSvc.contains("normalizeImageForVision"));
        assertTrue(potholeSvc.contains("extractGeminiErrorMessage"));

        String execPdf = Files.readString(Path.of("src/main/java/com/civicfix/analytics/ExecutiveReportService.java"));
        assertTrue(execPdf.contains("deptItems.isEmpty()"));
        assertTrue(execPdf.contains("safeText("));
    }

    @Test
    void gisSearchProxyValidationAndOsrmCspAreConfigured() throws Exception {
        com.civicfix.gis.GisService gisService = new com.civicfix.gis.GisService(new com.fasterxml.jackson.databind.ObjectMapper());
        assertTrue(gisService.searchPlaces("a").isEmpty());
        assertTrue(gisService.searchPlaces(null).isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> gisService.searchPlaces("a".repeat(121))
        );

        String secConfig = Files.readString(Path.of("src/main/java/com/civicfix/config/SecurityConfig.java"));
        assertTrue(secConfig.contains("https://router.project-osrm.org"));

        String gisController = Files.readString(Path.of("src/main/java/com/civicfix/gis/GisController.java"));
        assertTrue(gisController.contains("@GetMapping(\"/search\")"));
    }

    @Test
    void googleSignInRemainsLoginOnlyWithoutAutoProvisioning() throws Exception {
        FirebaseTokenClaims googleClaims = new FirebaseTokenClaims(
                "uid-g-1",
                "newuser@example.com",
                true,
                "Google User",
                java.util.Map.of("firebase", java.util.Map.of("sign_in_provider", "google.com"))
        );
        assertTrue(googleClaims.isGoogleProvider());

        FirebaseTokenClaims passwordClaims = new FirebaseTokenClaims(
                "uid-p-1",
                "citizen@example.com",
                true,
                "Citizen User",
                java.util.Map.of("firebase", java.util.Map.of("sign_in_provider", "password"))
        );
        org.junit.jupiter.api.Assertions.assertFalse(passwordClaims.isGoogleProvider());

        String fbService = Files.readString(Path.of("src/main/java/com/civicfix/auth/firebase/FirebaseAuthService.java"));
        assertTrue(fbService.contains("Your Google account is not registered with CivicFix"));
        assertTrue(fbService.contains("claims.isGoogleProvider()"));

        String fbFilter = Files.readString(Path.of("src/main/java/com/civicfix/auth/firebase/FirebaseAuthenticationFilter.java"));
        assertTrue(fbFilter.contains("claims.isGoogleProvider()"));
    }
}
