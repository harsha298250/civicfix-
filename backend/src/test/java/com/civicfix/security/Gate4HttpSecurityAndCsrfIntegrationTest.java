package com.civicfix.security;

import com.civicfix.audit.AuditService;
import com.civicfix.auth.AuthController;
import com.civicfix.auth.AuthService;
import com.civicfix.auth.StaffActivationService;
import com.civicfix.auth.firebase.FirebaseAuthenticationFilter;
import com.civicfix.auth.firebase.FirebaseTokenClaims;
import com.civicfix.auth.firebase.FirebaseTokenVerifier;
import com.civicfix.common.exception.ConflictException;
import com.civicfix.common.exception.GlobalExceptionHandler;
import com.civicfix.complaint.ComplaintController;
import com.civicfix.complaint.ComplaintService;
import com.civicfix.complaint.dto.ComplaintResponse;
import com.civicfix.complaint.dto.CreateComplaintRequest;
import com.civicfix.complaint.dto.UpdatePriorityRequest;
import com.civicfix.config.SecurityConfig;
import com.civicfix.health.HealthController;
import com.civicfix.officer.OfficerAnalyticsService;
import com.civicfix.security.ratelimit.ClientIpResolver;
import com.civicfix.user.Role;
import com.civicfix.user.RoleName;
import com.civicfix.user.RoleRepository;
import com.civicfix.user.User;
import com.civicfix.user.UserRepository;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.test.context.support.WithSecurityContextTestExecutionListener;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.context.support.DirtiesContextBeforeModesTestExecutionListener;
import org.springframework.test.context.support.DirtiesContextTestExecutionListener;
import org.springframework.test.context.web.ServletTestExecutionListener;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Gate 4 (Tasks 02, 04, 05) HTTP Security, CSRF Filter-Chain, CSP Header & Optimistic-Lock REST 409 Integration Verification.
 * Boots the real Spring MVC DispatcherServlet + real Spring Security SecurityConfig FilterChain via SpringJUnitWebConfig
 * using lightweight JDK stubs (zero Mockito/ByteBuddy agent overhead, zero external PostgreSQL required).
 */
@SpringJUnitWebConfig(classes = {
        Gate4HttpSecurityAndCsrfIntegrationTest.TestConfig.class,
        SecurityConfig.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        GlobalExceptionHandler.class,
        FirebaseAuthenticationFilter.class,
        AuthController.class,
        ComplaintController.class,
        HealthController.class
})
@TestExecutionListeners(
        listeners = {
                ServletTestExecutionListener.class,
                DependencyInjectionTestExecutionListener.class,
                DirtiesContextBeforeModesTestExecutionListener.class,
                DirtiesContextTestExecutionListener.class,
                WithSecurityContextTestExecutionListener.class
        },
        mergeMode = TestExecutionListeners.MergeMode.REPLACE_DEFAULTS
)
class Gate4HttpSecurityAndCsrfIntegrationTest {

    static class StubComplaintService extends ComplaintService {
        RuntimeException nextPriorityException = null;
        String nextReferenceId = "CF-2026-99001";

        StubComplaintService() {
            super(null, null, null, null, null, null, null);
        }

        @Override
        public ComplaintResponse createComplaint(CreateComplaintRequest req, UserPrincipal principal, String ipAddress) {
            ComplaintResponse resp = new ComplaintResponse();
            resp.setId(UUID.randomUUID());
            resp.setReferenceId(nextReferenceId);
            resp.setTitle(req != null ? req.getTitle() : "Stub");
            return resp;
        }

        @Override
        public ComplaintResponse updatePriority(String idOrRef, UpdatePriorityRequest req, UserPrincipal principal, String ipAddress) {
            if (nextPriorityException != null) {
                throw nextPriorityException;
            }
            return new ComplaintResponse();
        }
    }

    static class StubFirebaseState {
        User userByUid = null;
    }

    @Configuration
    @EnableWebMvc
    static class TestConfig {
        @Bean
        static PropertySourcesPlaceholderConfigurer propertySourcesPlaceholderConfigurer() {
            return new PropertySourcesPlaceholderConfigurer();
        }

        @Bean StubFirebaseState stubFirebaseState() {
            return new StubFirebaseState();
        }

        @Bean AuthService authService() {
            return new AuthService(null, null, null, null, null, null, null) {
                @Override
                public void logout(HttpServletRequest req, HttpServletResponse res, UserPrincipal principal) {
                    // no-op for filter chain logout verification
                }
            };
        }

        @Bean StaffActivationService staffActivationService() {
            return new StaffActivationService(null, null, null, null, null, null, null);
        }

        @Bean ClientIpResolver clientIpResolver() {
            return new ClientIpResolver(false);
        }

        @Bean StubComplaintService complaintService() {
            return new StubComplaintService();
        }

        @Bean OfficerAnalyticsService officerAnalyticsService() {
            return new OfficerAnalyticsService(null);
        }

        @Bean UserRepository userRepository(StubFirebaseState fbState) {
            return (UserRepository) Proxy.newProxyInstance(
                    UserRepository.class.getClassLoader(),
                    new Class<?>[]{UserRepository.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                        if ("equals".equals(name)) return proxy == (args != null && args.length > 0 ? args[0] : null);
                        if ("toString".equals(name)) return "StubUserRepository";
                        if ("findByFirebaseUid".equals(name) && args != null && args.length == 1) {
                            if (fbState.userByUid != null && args[0].equals(fbState.userByUid.getFirebaseUid())) {
                                return Optional.of(fbState.userByUid);
                            }
                            return Optional.empty();
                        }
                        return Optional.empty();
                    }
            );
        }

        @Bean RoleRepository roleRepository() {
            return (RoleRepository) Proxy.newProxyInstance(
                    RoleRepository.class.getClassLoader(),
                    new Class<?>[]{RoleRepository.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                        if ("equals".equals(name)) return proxy == (args != null && args.length > 0 ? args[0] : null);
                        if ("toString".equals(name)) return "StubRoleRepository";
                        return Optional.empty();
                    }
            );
        }

        @Bean CustomUserDetailsService customUserDetailsService(UserRepository userRepository) {
            return new CustomUserDetailsService(userRepository);
        }

        @Bean FirebaseTokenVerifier firebaseTokenVerifier() {
            return idToken -> {
                if ("valid-firebase-jwt".equals(idToken)) {
                    return new FirebaseTokenClaims("fb-uid-gate4-test", "bearer@citizen.test", true, "Bearer Citizen", Map.of());
                }
                throw new com.civicfix.common.exception.UnauthorizedException("Invalid Firebase token");
            };
        }

        @Bean AuditService auditService() {
            return new AuditService(null);
        }
    }

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private StubComplaintService complaintService;

    @Autowired
    private StubFirebaseState fbState;

    private MockMvc mockMvc;
    private UserPrincipal citizenPrincipal;
    private UserPrincipal officerPrincipal;

    @BeforeEach
    void setUp() {
        complaintService.nextPriorityException = null;
        complaintService.nextReferenceId = "CF-2026-99001";
        fbState.userByUid = null;

        mockMvc = MockMvcBuilders
                .webAppContextSetup(wac)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        User citizen = new User();
        citizen.setId(UUID.randomUUID());
        citizen.setFullName("Citizen Maya");
        citizen.setEmail("maya@citizen.test");
        citizen.setAccountStatus("ACTIVE");
        citizen.setEmailVerified(true);
        citizen.setRoles(Set.of(new Role(RoleName.CITIZEN)));
        citizenPrincipal = new UserPrincipal(citizen);

        User officer = new User();
        officer.setId(UUID.randomUUID());
        officer.setFullName("Officer Ravi");
        officer.setEmail("ravi@officer.test");
        officer.setWard("Ward 08, Anna Nagar");
        officer.setAccountStatus("ACTIVE");
        officer.setEmailVerified(true);
        officer.setRoles(Set.of(new Role(RoleName.OFFICER)));
        officerPrincipal = new UserPrincipal(officer);
    }

    @Test
    @DisplayName("Task 04.1: GET /api/auth/csrf issues XSRF-TOKEN cookie (HttpOnly=false) and matching token payload")
    void csrfEndpointIssuesCookieAndPayload() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.headerName").value("X-XSRF-TOKEN"))
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andExpect(cookie().httpOnly("XSRF-TOKEN", false))
                .andReturn();

        Cookie xsrfCookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(xsrfCookie);
        assertFalse(xsrfCookie.getValue().isBlank());
    }

    @Test
    @DisplayName("Task 04.2: Valid session + matching XSRF-TOKEN cookie and X-XSRF-TOKEN header allows protected mutation")
    void validSessionAndCsrfTokenAllowMutation() throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie xsrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(xsrfCookie);

        String validBody = """
                {
                  "title": "Broken streetlight on 4th Avenue",
                  "description": "Streetlight lamp pole has been dark for three consecutive nights.",
                  "category": "Streetlights & Electrical",
                  "address": "4th Avenue, Anna Nagar, Chennai",
                  "ward": "Ward 08, Anna Nagar"
                }
                """;

        mockMvc.perform(post("/api/complaints")
                        .with(SecurityMockMvcRequestPostProcessors.user(citizenPrincipal))
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.referenceId").value("CF-2026-99001"));
    }

    @Test
    @DisplayName("Task 04.3: Missing or invalid CSRF token rejects cookie-authenticated mutation with HTTP 403 CSRF error")
    void missingOrInvalidCsrfTokenRejectsMutation() throws Exception {
        String validBody = """
                {
                  "title": "Pothole hazard near school gate",
                  "description": "Large pothole collecting stagnant water after light rain.",
                  "category": "Roads & Potholes",
                  "address": "2nd Main Road, Anna Nagar",
                  "ward": "Ward 08, Anna Nagar"
                }
                """;

        mockMvc.perform(post("/api/complaints")
                        .with(SecurityMockMvcRequestPostProcessors.user(citizenPrincipal))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message", containsString("Security token validation failed")));

        mockMvc.perform(post("/api/complaints")
                        .with(SecurityMockMvcRequestPostProcessors.user(citizenPrincipal))
                        .cookie(new Cookie("XSRF-TOKEN", "real-cookie-value"))
                        .header("X-XSRF-TOKEN", "tampered-header-value")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message", containsString("Security token validation failed")));
    }

    @Test
    @DisplayName("Task 04.7: RBAC 403 rejection emits role-authorization message (distinct from CSRF 403)")
    void rbac403DistinctFromCsrf403() throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie xsrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(xsrfCookie);

        String assignBody = String.format("{\"workerId\":\"%s\",\"notes\":\"Dispatch crew\"}", UUID.randomUUID());

        // 1. Method-level @PreAuthorize RBAC 403 (handled via GlobalExceptionHandler)
        mockMvc.perform(post("/api/complaints/" + UUID.randomUUID() + "/assign")
                        .with(SecurityMockMvcRequestPostProcessors.user(citizenPrincipal))
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message", containsString("Access Denied")))
                .andExpect(jsonPath("$.message", not(containsStringIgnoringCase("token validation"))))
                .andExpect(jsonPath("$.message", not(containsStringIgnoringCase("csrf"))));

        // 2. URL-level SecurityConfig RBAC 403 (handled via RestAccessDeniedHandler)
        mockMvc.perform(post("/api/admin/users")
                        .with(SecurityMockMvcRequestPostProcessors.user(citizenPrincipal))
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message", containsString("Access Denied: Your assigned role")))
                .andExpect(jsonPath("$.message", not(containsStringIgnoringCase("token validation"))));
    }

    @Test
    @DisplayName("Task 04.9: Bearer-token Firebase auth bypasses CSRF safely and authenticates via FirebaseAuthenticationFilter")
    void bearerTokenAuthenticationFunctionalWithoutCsrf() throws Exception {
        String firebaseUid = "fb-uid-gate4-test";
        User fbUser = new User();
        fbUser.setId(UUID.randomUUID());
        fbUser.setFullName("Bearer Citizen");
        fbUser.setEmail("bearer@citizen.test");
        fbUser.setFirebaseUid(firebaseUid);
        fbUser.setAccountStatus("ACTIVE");
        fbUser.setEmailVerified(true);
        fbUser.setRoles(Set.of(new Role(RoleName.CITIZEN)));
        fbState.userByUid = fbUser;
        complaintService.nextReferenceId = "CF-2026-99002";

        String validBody = """
                {
                  "title": "Blocked stormwater drain",
                  "description": "Stormwater drain grate clogged with debris near junction.",
                  "category": "Water & Sanitation Leakage",
                  "address": "3rd Street, Anna Nagar",
                  "ward": "Ward 08, Anna Nagar"
                }
                """;

        mockMvc.perform(post("/api/complaints")
                        .header("Authorization", "Bearer valid-firebase-jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.referenceId").value("CF-2026-99002"));
    }

    @Test
    @DisplayName("Task 04.10: Logout enforces CSRF token and returns 200 when valid CSRF provided")
    void logoutRespectsCsrfProtection() throws Exception {
        mockMvc.perform(post("/api/auth/logout")
                        .with(SecurityMockMvcRequestPostProcessors.user(citizenPrincipal)))
                .andExpect(status().isForbidden());

        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie xsrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");

        mockMvc.perform(post("/api/auth/logout")
                        .with(SecurityMockMvcRequestPostProcessors.user(citizenPrincipal))
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @DisplayName("Task 05: HTTP responses include exact SecurityConfig Content-Security-Policy and hardening headers")
    void httpResponsesIncludeActualCspAndSecurityHeaders() throws Exception {
        String expectedCsp = "default-src 'self'; " +
                "script-src 'self' https://apis.google.com; " +
                "style-src 'self' 'unsafe-inline'; " +
                "img-src 'self' data: blob: https://*.tile.openstreetmap.org https://images.unsplash.com; " +
                "connect-src 'self' https://*.tile.openstreetmap.org https://router.project-osrm.org https://identitytoolkit.googleapis.com https://securetoken.googleapis.com https://www.googleapis.com https://apis.google.com; " +
                "font-src 'self' data:; " +
                "frame-src 'self' https://civicfix-15ee3.firebaseapp.com https://accounts.google.com; " +
                "frame-ancestors 'none'; " +
                "object-src 'none'; " +
                "base-uri 'self';";

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", expectedCsp))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Permissions-Policy", "camera=(self), microphone=(), geolocation=(self)"));
    }

    @Test
    @DisplayName("Task 02 (REST Layer): Stale version ConflictException and ObjectOptimisticLockingFailureException return HTTP 409 Conflict")
    void optimisticLockConflictMapsToHttp409() throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie xsrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
        assertNotNull(xsrfCookie);

        String complaintId = UUID.randomUUID().toString();
        String patchBody = """
                {
                  "priority": "HIGH",
                  "reason": "Escalated hazard near transit stop",
                  "version": 1
                }
                """;

        complaintService.nextPriorityException = new ConflictException("Complaint has been modified by another process. Please refresh and try again.");

        mockMvc.perform(patch("/api/complaints/" + complaintId + "/priority")
                        .with(SecurityMockMvcRequestPostProcessors.user(officerPrincipal))
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message", containsString("modified by another process")));

        complaintService.nextPriorityException = new ObjectOptimisticLockingFailureException("Complaint", complaintId);

        mockMvc.perform(patch("/api/complaints/" + complaintId + "/priority")
                        .with(SecurityMockMvcRequestPostProcessors.user(officerPrincipal))
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message", containsString("modified by another transaction or user")));
    }
}
