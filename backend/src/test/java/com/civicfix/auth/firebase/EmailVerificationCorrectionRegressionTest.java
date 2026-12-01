package com.civicfix.auth.firebase;

import com.civicfix.audit.AuditService;
import com.civicfix.auth.dto.AuthUserResponse;
import com.civicfix.auth.dto.FirebaseSessionRequest;
import com.civicfix.common.exception.BadRequestException;
import com.civicfix.common.exception.ForbiddenException;
import com.civicfix.complaint.ComplaintPriority;
import com.civicfix.complaint.ComplaintRepository;
import com.civicfix.complaint.ComplaintService;
import com.civicfix.complaint.dto.CreateComplaintRequest;
import com.civicfix.mail.EmailOutboxService;
import com.civicfix.security.UserPrincipal;
import com.civicfix.security.ratelimit.ClientIpResolver;
import com.civicfix.user.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("CivicFix Phase 2 — Email Verification Correction & Security Regression Tests")
class EmailVerificationCorrectionRegressionTest {

    @Mock
    private FirebaseTokenVerifier tokenVerifier;

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private ClientIpResolver clientIpResolver;

    @Mock
    private AuditService auditService;

    @Mock
    private EmailOutboxService emailOutboxService;

    @Mock
    private ComplaintRepository complaintRepository;

    private FirebaseAuthenticationFilter filter;
    private FirebaseAuthService firebaseAuthService;
    private ComplaintService complaintService;

    private Role citizenRole;
    private Role officerRole;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        citizenRole = new Role(RoleName.CITIZEN);
        officerRole = new Role(RoleName.OFFICER);

        filter = new FirebaseAuthenticationFilter(
                tokenVerifier,
                userRepository,
                roleRepository,
                passwordEncoder,
                clientIpResolver,
                auditService,
                emailOutboxService
        );

        firebaseAuthService = new FirebaseAuthService(
                userRepository,
                roleRepository,
                passwordEncoder,
                auditService,
                tokenVerifier,
                clientIpResolver,
                emailOutboxService
        );

        complaintService = new ComplaintService(
                complaintRepository,
                null,
                null,
                null,
                userRepository,
                auditService,
                null
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Test 1 — Unverified Bearer registration provisions as PENDING_VERIFICATION and denies SecurityContext")
    void test1_UnverifiedBearerRegistration_PendingVerification() throws Exception {
        String uid = "uid-unverified-reg-1";
        String email = "unverified.new@civicfix.in";

        when(tokenVerifier.verifyIdToken("token-unverified"))
                .thenReturn(new FirebaseTokenClaims(uid, email, false, "Unverified Citizen", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase(email)).thenReturn(Optional.empty());
        when(roleRepository.findByName(RoleName.CITIZEN)).thenReturn(Optional.of(citizenRole));
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$encodedHashMock");
        when(clientIpResolver.resolveClientIp(any())).thenReturn("127.0.0.1");

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        when(userRepository.save(userCaptor.capture())).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token-unverified");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        // Assert User saved with PENDING_VERIFICATION and emailVerified=false
        User savedUser = userCaptor.getValue();
        assertEquals("PENDING_VERIFICATION", savedUser.getAccountStatus(), "New unverified user must be PENDING_VERIFICATION");
        assertFalse(savedUser.isEmailVerified(), "emailVerified must be false");
        assertTrue(savedUser.hasRole(RoleName.CITIZEN));

        // Assert SecurityContext remains unauthenticated
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNull(auth, "Unverified user must NOT receive an authenticated Spring Security context");
    }

    @Test
    @DisplayName("Test 2 — Verified Bearer registration provisions as ACTIVE and establishes SecurityContext")
    void test2_VerifiedBearerRegistration_Active() throws Exception {
        String uid = "uid-verified-reg-2";
        String email = "verified.new@civicfix.in";

        when(tokenVerifier.verifyIdToken("token-verified"))
                .thenReturn(new FirebaseTokenClaims(uid, email, true, "Verified Citizen", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase(email)).thenReturn(Optional.empty());
        when(roleRepository.findByName(RoleName.CITIZEN)).thenReturn(Optional.of(citizenRole));
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$encodedHashMock");
        when(clientIpResolver.resolveClientIp(any())).thenReturn("127.0.0.1");

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        when(userRepository.save(userCaptor.capture())).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token-verified");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        // Assert User saved with ACTIVE and emailVerified=true
        User savedUser = userCaptor.getValue();
        assertEquals("ACTIVE", savedUser.getAccountStatus(), "Verified user must be ACTIVE");
        assertTrue(savedUser.isEmailVerified(), "emailVerified must be true");

        // Assert SecurityContext contains authenticated UserPrincipal with ROLE_CITIZEN
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth, "Verified user must receive authenticated Spring Security context");
        UserPrincipal principal = (UserPrincipal) auth.getPrincipal();
        assertEquals(email, principal.getEmail());
        assertTrue(principal.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_CITIZEN")));
    }

    @Test
    @DisplayName("Test 3 — Subsequent email verification transitions PENDING_VERIFICATION to ACTIVE and authenticates")
    void test3_SubsequentEmailVerification_TransitionsPendingToActive() throws Exception {
        String uid = "uid-pending-to-active-3";
        String email = "verify.later@civicfix.in";

        User pendingUser = new User();
        pendingUser.setId(UUID.randomUUID());
        pendingUser.setFullName("Verify Later");
        pendingUser.setEmail(email);
        pendingUser.setFirebaseUid(uid);
        pendingUser.setAccountStatus("PENDING_VERIFICATION");
        pendingUser.setEmailVerified(false);
        pendingUser.setRoles(Set.of(citizenRole));

        when(tokenVerifier.verifyIdToken("token-now-verified"))
                .thenReturn(new FirebaseTokenClaims(uid, email, true, "Verify Later", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.of(pendingUser));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token-now-verified");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        // Verify status transitioned to ACTIVE and emailVerified became true
        assertEquals("ACTIVE", pendingUser.getAccountStatus(), "Status must transition from PENDING_VERIFICATION to ACTIVE");
        assertTrue(pendingUser.isEmailVerified(), "emailVerified must become true");
        verify(userRepository, times(1)).save(pendingUser);

        // Verify SecurityContext is populated
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth, "User should now be authenticated in SecurityContext");
        UserPrincipal principal = (UserPrincipal) auth.getPrincipal();
        assertEquals("ACTIVE", principal.isEnabled() ? "ACTIVE" : "INACTIVE");
    }

    @Test
    @DisplayName("Test 4 — Suspended account protection: never reactivated by email verification")
    void test4_SuspendedAccountProtection_NeverReactivatedByEmailVerification() throws Exception {
        String uid = "uid-suspended-4";
        String email = "suspended@civicfix.in";

        User suspendedUser = new User();
        suspendedUser.setId(UUID.randomUUID());
        suspendedUser.setFullName("Suspended Resident");
        suspendedUser.setEmail(email);
        suspendedUser.setFirebaseUid(uid);
        suspendedUser.setAccountStatus("SUSPENDED");
        suspendedUser.setEmailVerified(false);
        suspendedUser.setRoles(Set.of(citizenRole));

        when(tokenVerifier.verifyIdToken("token-suspended-user"))
                .thenReturn(new FirebaseTokenClaims(uid, email, true, "Suspended Resident", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.of(suspendedUser));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token-suspended-user");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        // Assert status remains SUSPENDED
        assertEquals("SUSPENDED", suspendedUser.getAccountStatus(), "SUSPENDED account must NEVER be reactivated");
        // emailVerified is synchronized
        assertTrue(suspendedUser.isEmailVerified());
        verify(userRepository, times(1)).save(suspendedUser);

        // Assert SecurityContext remains unauthenticated
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNull(auth, "Suspended user must NOT receive authenticated SecurityContext");
    }

    @Test
    @DisplayName("Test 5 — Disabled account protection: never reactivated by email verification")
    void test5_DisabledAccountProtection_NeverReactivatedByEmailVerification() throws Exception {
        String uid = "uid-disabled-5";
        String email = "disabled@civicfix.in";

        User disabledUser = new User();
        disabledUser.setId(UUID.randomUUID());
        disabledUser.setFullName("Disabled Resident");
        disabledUser.setEmail(email);
        disabledUser.setFirebaseUid(uid);
        disabledUser.setAccountStatus("DISABLED");
        disabledUser.setEmailVerified(false);
        disabledUser.setRoles(Set.of(citizenRole));

        when(tokenVerifier.verifyIdToken("token-disabled-user"))
                .thenReturn(new FirebaseTokenClaims(uid, email, true, "Disabled Resident", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.of(disabledUser));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token-disabled-user");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        // Assert status remains DISABLED
        assertEquals("DISABLED", disabledUser.getAccountStatus(), "DISABLED account must NEVER be reactivated");
        // Assert SecurityContext remains unauthenticated
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNull(auth, "Disabled user must NOT receive authenticated SecurityContext");
    }

    @Test
    @DisplayName("Test 6 — Deleted account protection: never reactivated by email verification")
    void test6_DeletedAccountProtection_NeverReactivatedByEmailVerification() throws Exception {
        String uid = "uid-deleted-6";
        String email = "deleted_user@civicfix.in";

        User deletedUser = new User();
        deletedUser.setId(UUID.randomUUID());
        deletedUser.setFullName("Deleted Resident");
        deletedUser.setEmail(email);
        deletedUser.setFirebaseUid(uid);
        deletedUser.setAccountStatus("DELETED");
        deletedUser.setEmailVerified(false);
        deletedUser.setRoles(Set.of(citizenRole));

        when(tokenVerifier.verifyIdToken("token-deleted-user"))
                .thenReturn(new FirebaseTokenClaims(uid, email, true, "Deleted Resident", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.of(deletedUser));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token-deleted-user");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        // Assert status remains DELETED
        assertEquals("DELETED", deletedUser.getAccountStatus(), "DELETED account must NEVER be reactivated");
        // Assert SecurityContext remains unauthenticated
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNull(auth, "Deleted user must NOT receive authenticated SecurityContext");
    }

    @Test
    @DisplayName("Test 7 — Pending staff activation protection: never reactivated by email verification")
    void test7_PendingStaffActivationProtection_NeverReactivatedByEmailVerification() throws Exception {
        String uid = "uid-pending-staff-7";
        String email = "staff.invited@civicfix.gov";

        User staffUser = new User();
        staffUser.setId(UUID.randomUUID());
        staffUser.setFullName("Invited Staff");
        staffUser.setEmail(email);
        staffUser.setFirebaseUid(uid);
        staffUser.setAccountStatus("PENDING_ACTIVATION");
        staffUser.setEmailVerified(false);
        staffUser.setRoles(Set.of(officerRole));

        when(tokenVerifier.verifyIdToken("token-staff-invited"))
                .thenReturn(new FirebaseTokenClaims(uid, email, true, "Invited Staff", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.of(staffUser));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token-staff-invited");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        // Assert status remains PENDING_ACTIVATION
        assertEquals("PENDING_ACTIVATION", staffUser.getAccountStatus(), "PENDING_ACTIVATION staff account must NEVER transition to ACTIVE via email verification");
        // Assert SecurityContext remains unauthenticated
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNull(auth, "Pending activation staff must NOT receive authenticated SecurityContext");
    }

    @Test
    @DisplayName("Test 8 — Existing staff role preservation: links only when verified, preserves municipal roles")
    void test8_ExistingStaffRolePreservation_LinksOnlyWhenVerified() throws Exception {
        String uid = "uid-officer-staff-8";
        String email = "officer.preserve@civicfix.gov";

        User preProvisionedOfficer = new User();
        preProvisionedOfficer.setId(UUID.randomUUID());
        preProvisionedOfficer.setFullName("Officer Chennai");
        preProvisionedOfficer.setEmail(email);
        preProvisionedOfficer.setWard("Ward 04, Anna Nagar");
        preProvisionedOfficer.setDepartment("Roads & Traffic");
        preProvisionedOfficer.setAccountStatus("ACTIVE");
        preProvisionedOfficer.setEmailVerified(true);
        preProvisionedOfficer.setRoles(Set.of(officerRole));

        // Part A: Unverified email rejects linking
        when(tokenVerifier.verifyIdToken("token-unverified-staff"))
                .thenReturn(new FirebaseTokenClaims(uid, email, false, "Officer Chennai", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase(email)).thenReturn(Optional.of(preProvisionedOfficer));

        MockHttpServletRequest req1 = new MockHttpServletRequest();
        req1.addHeader("Authorization", "Bearer token-unverified-staff");
        MockHttpServletResponse res1 = new MockHttpServletResponse();
        MockFilterChain chain1 = new MockFilterChain();

        filter.doFilter(req1, res1, chain1);
        assertNull(SecurityContextHolder.getContext().getAuthentication(), "Unverified token must reject linking");

        // Part B: Verified email links successfully and preserves ROLE_OFFICER
        when(tokenVerifier.verifyIdToken("token-verified-staff"))
                .thenReturn(new FirebaseTokenClaims(uid, email, true, "Officer Chennai", Map.of()));
        when(clientIpResolver.resolveClientIp(any())).thenReturn("127.0.0.1");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        MockHttpServletRequest req2 = new MockHttpServletRequest();
        req2.addHeader("Authorization", "Bearer token-verified-staff");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        MockFilterChain chain2 = new MockFilterChain();

        filter.doFilter(req2, res2, chain2);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth, "Verified token must link and authenticate");
        UserPrincipal principal = (UserPrincipal) auth.getPrincipal();
        assertEquals(email, principal.getEmail());
        assertTrue(principal.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_OFFICER")));
        assertFalse(principal.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_CITIZEN")), "Officer role must NOT be overwritten with CITIZEN");
        assertEquals("Ward 04, Anna Nagar", principal.getWard(), "Ward assignment must be preserved");
    }

    @Test
    @DisplayName("Test 9 — Complaint submission defense: unverified citizen strictly blocked by ComplaintService")
    void test9_ComplaintSubmissionDefense_UnverifiedCitizenBlocked() {
        UUID citizenId = UUID.randomUUID();
        User unverifiedCitizen = new User();
        unverifiedCitizen.setId(citizenId);
        unverifiedCitizen.setFullName("Unverified Submitter");
        unverifiedCitizen.setEmail("unverified@civicfix.in");
        unverifiedCitizen.setAccountStatus("ACTIVE"); // even if accountStatus was somehow ACTIVE
        unverifiedCitizen.setEmailVerified(false);    // emailVerified is false!
        unverifiedCitizen.setRoles(Set.of(citizenRole));

        when(userRepository.findById(citizenId)).thenReturn(Optional.of(unverifiedCitizen));

        UserPrincipal principal = new UserPrincipal(unverifiedCitizen);

        CreateComplaintRequest req = new CreateComplaintRequest();
        req.setTitle("Pothole on Main Road");
        req.setDescription("Dangerous road pothole near junction");
        req.setCategory("ROADS");
        req.setPriority(ComplaintPriority.HIGH);
        req.setLatitude(new BigDecimal("13.0827"));
        req.setLongitude(new BigDecimal("80.2707"));
        req.setAddress("Poonamallee High Road, Chennai");
        req.setWard("Ward 04");

        ForbiddenException ex = assertThrows(ForbiddenException.class, () ->
                complaintService.createComplaint(req, null, principal, "127.0.0.1"));

        assertTrue(ex.getMessage().contains("Email verification is required before submitting complaints"));
        verify(complaintRepository, never()).save(any());
    }

    @Test
    @DisplayName("Test 10 — Session-mode regression: verified users establish sessions, unverified users blocked")
    void test10_SessionModeRegression_VerifiedEstablishesSessionUnverifiedBlocked() {
        String uid = "fb-session-uid-10";
        String email = "session.citizen@civicfix.in";

        // Scenario A: Unverified token
        when(tokenVerifier.verifyIdToken("session-token-unverified"))
                .thenReturn(new FirebaseTokenClaims(uid, email, false, "Session Citizen", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase(email)).thenReturn(Optional.empty());
        when(roleRepository.findByName(RoleName.CITIZEN)).thenReturn(Optional.of(citizenRole));
        when(passwordEncoder.encode(anyString())).thenReturn("$2a$10$encodedHashMock");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        when(userRepository.save(captor.capture())).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });

        FirebaseSessionRequest reqUnverified = new FirebaseSessionRequest();
        reqUnverified.setIdToken("session-token-unverified");

        MockHttpServletRequest httpReq = new MockHttpServletRequest();
        MockHttpServletResponse httpRes = new MockHttpServletResponse();

        AuthUserResponse resp = firebaseAuthService.authenticateFirebaseUser(reqUnverified, httpReq, httpRes);

        assertEquals("PENDING_VERIFICATION", resp.getAccountStatus(), "Unverified session registration must be PENDING_VERIFICATION");
        assertFalse(resp.isEmailVerified());
        assertNull(httpReq.getSession(false), "Session must NOT be established for unverified user");

        // Scenario B: Subsequent sign-in with verified token
        User existingPending = captor.getValue();
        when(tokenVerifier.verifyIdToken("session-token-verified"))
                .thenReturn(new FirebaseTokenClaims(uid, email, true, "Session Citizen", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.of(existingPending));

        FirebaseSessionRequest reqVerified = new FirebaseSessionRequest();
        reqVerified.setIdToken("session-token-verified");

        MockHttpServletRequest httpReq2 = new MockHttpServletRequest();
        MockHttpServletResponse httpRes2 = new MockHttpServletResponse();

        AuthUserResponse resp2 = firebaseAuthService.authenticateFirebaseUser(reqVerified, httpReq2, httpRes2);

        assertEquals("ACTIVE", resp2.getAccountStatus(), "Status must transition to ACTIVE");
        assertTrue(resp2.isEmailVerified());
        assertNotNull(httpReq2.getSession(false), "Session MUST be established for verified user");
    }
}
