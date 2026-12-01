package com.civicfix.security;

import com.civicfix.audit.AuditService;
import com.civicfix.auth.AuthController;
import com.civicfix.auth.AuthService;
import com.civicfix.auth.StaffActivationService;
import com.civicfix.auth.firebase.FirebaseAdminTokenVerifier;
import com.civicfix.auth.firebase.FirebaseAuthenticationFilter;
import com.civicfix.auth.firebase.FirebaseTokenClaims;
import com.civicfix.auth.firebase.FirebaseTokenVerifier;
import com.civicfix.common.exception.GlobalExceptionHandler;
import com.civicfix.common.exception.UnauthorizedException;
import com.civicfix.complaint.ComplaintController;
import com.civicfix.complaint.ComplaintService;
import com.civicfix.complaint.dto.ComplaintResponse;
import com.civicfix.complaint.dto.CreateComplaintRequest;
import com.civicfix.complaint.dto.UpdatePriorityRequest;
import com.civicfix.config.FirebaseProperties;
import com.civicfix.config.SecurityConfig;
import com.civicfix.health.HealthController;
import com.civicfix.officer.OfficerAnalyticsService;
import com.civicfix.security.ratelimit.ClientIpResolver;
import com.civicfix.user.Role;
import com.civicfix.user.RoleName;
import com.civicfix.user.RoleRepository;
import com.civicfix.user.User;
import com.civicfix.user.UserRepository;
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
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.context.support.DirtiesContextBeforeModesTestExecutionListener;
import org.springframework.test.context.support.DirtiesContextTestExecutionListener;
import org.springframework.test.context.web.ServletTestExecutionListener;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Gate 4 Task 08 & Multi-Role Bearer Authorization Verification.
 * Exercises FirebaseAdminTokenVerifier fail-closed behavior plus FirebaseAuthenticationFilter
 * over the real Spring Security FilterChain across expired, revoked, audience-mismatch,
 * unverified linking, suspended account, and five-role authorization scenarios.
 */
@SpringJUnitWebConfig(classes = {
        Gate4FirebaseAuthAndRevocationTest.TestConfig.class,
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
                DirtiesContextTestExecutionListener.class
        },
        mergeMode = TestExecutionListeners.MergeMode.REPLACE_DEFAULTS
)
class Gate4FirebaseAuthAndRevocationTest {

    static class StubDirectoryState {
        final Map<String, User> byUid = new HashMap<>();
        final Map<String, User> byEmail = new HashMap<>();

        void clear() {
            byUid.clear();
            byEmail.clear();
        }

        void register(User user) {
            if (user.getFirebaseUid() != null) {
                byUid.put(user.getFirebaseUid(), user);
            }
            if (user.getEmail() != null) {
                byEmail.put(user.getEmail().toLowerCase(), user);
            }
        }
    }

    static class StubComplaintService extends ComplaintService {
        StubComplaintService() {
            super(null, null, null, null, null, null, null);
        }

        @Override
        public ComplaintResponse createComplaint(CreateComplaintRequest req, UserPrincipal principal, String ipAddress) {
            ComplaintResponse resp = new ComplaintResponse();
            resp.setId(UUID.randomUUID());
            resp.setReferenceId("CF-2026-FB-001");
            resp.setTitle(req != null ? req.getTitle() : "Stub");
            return resp;
        }

        @Override
        public ComplaintResponse updatePriority(String idOrRef, UpdatePriorityRequest req, UserPrincipal principal, String ipAddress) {
            return new ComplaintResponse();
        }
    }

    @Configuration
    @EnableWebMvc
    static class TestConfig {
        @Bean
        static PropertySourcesPlaceholderConfigurer propertySourcesPlaceholderConfigurer() {
            return new PropertySourcesPlaceholderConfigurer();
        }

        @Bean StubDirectoryState stubDirectoryState() {
            return new StubDirectoryState();
        }

        @Bean AuthService authService(UserRepository userRepository) {
            return new AuthService(userRepository, null, null, null, null, null, null) {
                @Override
                public void logout(HttpServletRequest req, HttpServletResponse res, UserPrincipal principal) {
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

        @Bean UserRepository userRepository(StubDirectoryState directory) {
            return (UserRepository) Proxy.newProxyInstance(
                    UserRepository.class.getClassLoader(),
                    new Class<?>[]{UserRepository.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                        if ("equals".equals(name)) return proxy == (args != null && args.length > 0 ? args[0] : null);
                        if ("toString".equals(name)) return "Gate4DirectoryUserRepository";
                        if ("findById".equals(name) && args != null && args.length == 1 && args[0] instanceof UUID id) {
                            return directory.byEmail.values().stream().filter(u -> id.equals(u.getId())).findFirst();
                        }
                        if ("findByFirebaseUid".equals(name) && args != null && args.length == 1 && args[0] != null) {
                            return Optional.ofNullable(directory.byUid.get(args[0].toString()));
                        }
                        if ("findByEmailIgnoreCase".equals(name) && args != null && args.length == 1 && args[0] != null) {
                            return Optional.ofNullable(directory.byEmail.get(args[0].toString().toLowerCase()));
                        }
                        if ("save".equals(name) && args != null && args.length == 1 && args[0] instanceof User u) {
                            if (u.getId() == null) u.setId(UUID.randomUUID());
                            directory.register(u);
                            return u;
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
                        if ("toString".equals(name)) return "Gate4RoleRepository";
                        if ("findByName".equals(name) && args != null && args.length == 1 && args[0] instanceof RoleName rn) {
                            return Optional.of(new Role(rn));
                        }
                        if ("save".equals(name) && args != null && args.length == 1) return args[0];
                        return Optional.empty();
                    }
            );
        }

        @Bean CustomUserDetailsService customUserDetailsService(UserRepository userRepository) {
            return new CustomUserDetailsService(userRepository);
        }

        @Bean FirebaseTokenVerifier firebaseTokenVerifier() {
            return idToken -> switch (idToken) {
                case "expired-token" -> throw new UnauthorizedException("Firebase authentication token has expired. Please sign in again.");
                case "revoked-token" -> throw new UnauthorizedException("Firebase session has been revoked. Please sign in again.");
                case "wrong-aud-token" -> throw new UnauthorizedException("Firebase token audience mismatch. Expected project: civicfix-15ee3");
                case "unverified-email-token" -> new FirebaseTokenClaims("uid-unverified-link", "existing@citizen.test", false, "Unverified Link", Map.of());
                case "conflicting-uid-token" -> new FirebaseTokenClaims("uid-intruder", "linked@citizen.test", true, "Intruder", Map.of());
                case "suspended-user-token" -> new FirebaseTokenClaims("uid-suspended", "suspended@citizen.test", true, "Suspended Citizen", Map.of());
                case "citizen-token" -> new FirebaseTokenClaims("uid-citizen", "citizen@civicfix.test", true, "Citizen Role", Map.of());
                case "worker-token" -> new FirebaseTokenClaims("uid-worker", "worker@civicfix.test", true, "Worker Role", Map.of());
                case "officer-token" -> new FirebaseTokenClaims("uid-officer", "officer@civicfix.test", true, "Officer Role", Map.of());
                case "supervisor-token" -> new FirebaseTokenClaims("uid-supervisor", "supervisor@civicfix.test", true, "Supervisor Role", Map.of());
                case "admin-token" -> new FirebaseTokenClaims("uid-admin", "admin@civicfix.test", true, "Admin Role", Map.of());
                default -> throw new UnauthorizedException("Invalid Firebase authentication token.");
            };
        }

        @Bean AuditService auditService() {
            return new AuditService(null);
        }
    }

    @Autowired private WebApplicationContext wac;
    @Autowired private StubDirectoryState directory;

    private MockMvc mockMvc;

    private static User buildUser(String uid, String email, RoleName roleName, String status, boolean verified) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setFirebaseUid(uid);
        u.setEmail(email);
        u.setFullName(roleName.name() + " User");
        u.setAccountStatus(status);
        u.setEmailVerified(verified);
        u.setWard("Ward 12");
        u.setRoles(Set.of(new Role(roleName)));
        return u;
    }

    @BeforeEach
    void setUp() {
        directory.clear();
        mockMvc = MockMvcBuilders.webAppContextSetup(wac)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        directory.register(buildUser("uid-citizen", "citizen@civicfix.test", RoleName.CITIZEN, "ACTIVE", true));
        directory.register(buildUser("uid-worker", "worker@civicfix.test", RoleName.WORKER, "ACTIVE", true));
        directory.register(buildUser("uid-officer", "officer@civicfix.test", RoleName.OFFICER, "ACTIVE", true));
        directory.register(buildUser("uid-supervisor", "supervisor@civicfix.test", RoleName.SUPERVISOR, "ACTIVE", true));
        directory.register(buildUser("uid-admin", "admin@civicfix.test", RoleName.ADMIN, "ACTIVE", true));
        directory.register(buildUser("uid-suspended", "suspended@civicfix.test", RoleName.CITIZEN, "SUSPENDED", true));

        User unlinkedExisting = buildUser(null, "existing@citizen.test", RoleName.CITIZEN, "ACTIVE", true);
        directory.register(unlinkedExisting);

        directory.register(buildUser("uid-legit-owner", "linked@citizen.test", RoleName.CITIZEN, "ACTIVE", true));
    }

    @Test
    @DisplayName("Task 08.1: FirebaseAdminTokenVerifier fails closed when blank token or FirebaseApp not initialized")
    void verifierFailsClosedWithoutLiveFirebaseSdk() {
        FirebaseProperties props = new FirebaseProperties();
        props.setProjectId("civicfix-15ee3");
        FirebaseAdminTokenVerifier verifier = new FirebaseAdminTokenVerifier(props);

        assertThrows(UnauthorizedException.class, () -> verifier.verifyIdToken(""));
        assertThrows(UnauthorizedException.class, () -> verifier.verifyIdToken(null));
        UnauthorizedException ex = assertThrows(UnauthorizedException.class, () -> verifier.verifyIdToken("synthetic.jwt.token"));
        assertNotNull(ex.getMessage());
        assertFalse(ex.getMessage().isBlank());
    }

    @Test
    @DisplayName("Task 08.2: Expired, revoked, and audience-mismatched Firebase Bearer tokens return HTTP 401")
    void expiredRevokedAndAudienceMismatchTokensReturn401() throws Exception {
        for (String badToken : new String[]{"expired-token", "revoked-token", "wrong-aud-token"}) {
            mockMvc.perform(get("/api/auth/me")
                            .header("Authorization", "Bearer " + badToken))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401));
        }
    }

    @Test
    @DisplayName("Task 08.3: Unverified email linking, UID conflict, and SUSPENDED user Bearer tokens return HTTP 401")
    void unverifiedLinkingUidConflictAndSuspendedUsersReturn401() throws Exception {
        for (String rejectedToken : new String[]{"unverified-email-token", "conflicting-uid-token", "suspended-user-token"}) {
            mockMvc.perform(get("/api/auth/me")
                            .header("Authorization", "Bearer " + rejectedToken))
                    .andExpect(status().isUnauthorized());
        }
        assertNull(directory.byEmail.get("existing@citizen.test").getFirebaseUid(),
                "Unverified Firebase claim must never bind UID to an existing local account");
    }

    @Test
    @DisplayName("Task 08.4: Active Citizen Bearer JWT authenticates /api/auth/me and bypasses CSRF safely")
    void activeCitizenBearerTokenAuthenticatesWithoutCsrfCookie() throws Exception {
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer citizen-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("CITIZEN"));

        String validBody = """
                {
                  "title": "Blocked storm drain near market",
                  "description": "Standing water is flooding the curb.",
                  "category": "Drainage & Flooding",
                  "address": "Market Street, Ward 12",
                  "ward": "Ward 12"
                }
                """;

        mockMvc.perform(post("/api/complaints")
                        .header("Authorization", "Bearer citizen-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.referenceId").value("CF-2026-FB-001"));
    }

    @Test
    @DisplayName("Task 08.5: Five-role Bearer authorization boundaries enforce 403 on unauthorized priority override and 200 for authorized roles")
    void fiveRoleBearerAuthorizationBoundariesEnforced() throws Exception {
        String id = UUID.randomUUID().toString();
        String body = """
                {
                  "priority": "HIGH",
                  "reason": "Safety verification"
                }
                """;

        // CITIZEN and WORKER must receive 403 Forbidden
        for (String lowPrivToken : new String[]{"citizen-token", "worker-token"}) {
            mockMvc.perform(patch("/api/complaints/" + id + "/priority")
                            .header("Authorization", "Bearer " + lowPrivToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden());
        }

        // OFFICER, SUPERVISOR, and ADMIN succeed (200 OK)
        for (String staffToken : new String[]{"officer-token", "supervisor-token", "admin-token"}) {
            mockMvc.perform(patch("/api/complaints/" + id + "/priority")
                            .header("Authorization", "Bearer " + staffToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk());
        }
    }
}
