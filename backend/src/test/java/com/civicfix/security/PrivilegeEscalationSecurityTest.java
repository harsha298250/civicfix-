package com.civicfix.security;

import com.civicfix.admin.AdminService;
import com.civicfix.admin.dto.AdminUserResponse;
import com.civicfix.admin.dto.UpdateUserStatusRequest;
import com.civicfix.audit.AuditService;
import com.civicfix.auth.dto.FirebaseSessionRequest;
import com.civicfix.auth.firebase.FirebaseAuthService;
import com.civicfix.auth.firebase.FirebaseTokenClaims;
import com.civicfix.auth.firebase.FirebaseTokenVerifier;
import com.civicfix.citizen.CitizenAccountService;
import com.civicfix.citizen.dto.DeleteAccountRequest;
import com.civicfix.citizen.dto.UpdateCitizenProfileRequest;
import com.civicfix.common.exception.BadRequestException;
import com.civicfix.common.exception.ConflictException;
import com.civicfix.common.exception.ForbiddenException;
import com.civicfix.complaint.ComplaintRepository;
import com.civicfix.complaint.ComplaintStatusHistoryRepository;
import com.civicfix.security.ratelimit.ClientIpResolver;
import com.civicfix.user.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("CivicFix Phase 2 — Privilege Escalation & Identity Security Tests")
class PrivilegeEscalationSecurityTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private ComplaintRepository complaintRepository;

    @Mock
    private ComplaintStatusHistoryRepository historyRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private FirebaseTokenVerifier tokenVerifier;

    @Mock
    private ClientIpResolver clientIpResolver;

    private CitizenAccountService citizenAccountService;
    private AdminService adminService;
    private FirebaseAuthService firebaseAuthService;

    private Role citizenRole;
    private Role officerRole;
    private Role adminRole;

    @BeforeEach
    void setUp() {
        citizenRole = new Role(RoleName.CITIZEN);
        officerRole = new Role(RoleName.OFFICER);
        adminRole = new Role(RoleName.ADMIN);

        citizenAccountService = new CitizenAccountService(
                userRepository,
                complaintRepository,
                historyRepository,
                auditService,
                passwordEncoder
        );

        adminService = new AdminService(
                userRepository,
                roleRepository,
                complaintRepository,
                null,
                auditService,
                passwordEncoder,
                null
        );

        firebaseAuthService = new FirebaseAuthService(
                userRepository,
                roleRepository,
                passwordEncoder,
                auditService,
                tokenVerifier,
                clientIpResolver
        );
    }

    @Test
    @DisplayName("1. Profile update cannot modify roles, status, trustScore, email, or firebaseUid (Privilege Escalation Prevention)")
    void testProfileUpdateCannotEscalatePrivileges() {
        UUID userId = UUID.randomUUID();
        User citizen = new User();
        citizen.setId(userId);
        citizen.setFullName("Ordinary Citizen");
        citizen.setEmail("citizen@civicfix.in");
        citizen.setFirebaseUid("firebase-uid-legit-123");
        citizen.setAccountStatus("ACTIVE");
        citizen.setTrustScore(90);
        citizen.setRoles(Set.of(citizenRole));

        when(userRepository.findById(userId)).thenReturn(Optional.of(citizen));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserPrincipal principal = new UserPrincipal(citizen);

        UpdateCitizenProfileRequest req = new UpdateCitizenProfileRequest();
        req.setName("Updated Citizen Name");
        req.setPhone("+91 98401 23456");
        req.setDistrict("Chennai Central");
        req.setZone("Zone 05");
        req.setWard("Ward 42");

        citizenAccountService.updateProfile(req, principal, "127.0.0.1");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();

        // Allowed updates
        assertEquals("Updated Citizen Name", saved.getFullName());
        assertEquals("+91 98401 23456", saved.getPhone());
        assertEquals("Chennai Central", saved.getDistrict());
        assertEquals("Zone 05", saved.getZone());
        assertEquals("Ward 42", saved.getWard());

        // Strictly immutable security attributes
        assertEquals("citizen@civicfix.in", saved.getEmail(), "Email must remain untouched");
        assertEquals("firebase-uid-legit-123", saved.getFirebaseUid(), "Firebase UID must remain untouched");
        assertEquals("ACTIVE", saved.getAccountStatus(), "Account status must remain untouched");
        assertEquals(90, saved.getTrustScore(), "Trust score must remain untouched");
        assertEquals(1, saved.getRoles().size());
        assertTrue(saved.hasRole(RoleName.CITIZEN));
        assertFalse(saved.hasRole(RoleName.ADMIN), "Resident cannot elevate to ADMIN");
    }

    @Test
    @DisplayName("2. Non-citizen accounts (Officer/Admin) cannot be deleted via resident self-deletion endpoint")
    void testNonCitizenAccountsCannotBeSelfDeleted() {
        UUID officerId = UUID.randomUUID();
        User officer = new User();
        officer.setId(officerId);
        officer.setFullName("Municipal Officer");
        officer.setEmail("officer@civicfix.gov");
        officer.setAccountStatus("ACTIVE");
        officer.setRoles(Set.of(officerRole));

        when(userRepository.findById(officerId)).thenReturn(Optional.of(officer));

        UserPrincipal principal = new UserPrincipal(officer);
        DeleteAccountRequest req = new DeleteAccountRequest("ValidPassword123!");

        ForbiddenException ex = assertThrows(ForbiddenException.class, () ->
                citizenAccountService.deleteCitizenAccount(req, principal, new MockHttpServletRequest(), "127.0.0.1"));

        assertTrue(ex.getMessage().contains("Only citizen resident accounts can be self-deleted"));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("3. Disabled or suspended user accounts are rejected from establishing a session")
    void testDisabledOrSuspendedUserRejectedFromSession() {
        String uid = "fb-suspended-123";
        String email = "suspended.user@civicfix.in";

        User suspended = new User();
        suspended.setId(UUID.randomUUID());
        suspended.setEmail(email);
        suspended.setFirebaseUid(uid);
        suspended.setAccountStatus("SUSPENDED");
        suspended.setEmailVerified(true);
        suspended.setRoles(Set.of(citizenRole));

        when(tokenVerifier.verifyIdToken("token-suspended"))
                .thenReturn(new FirebaseTokenClaims(uid, email, true, "Suspended User", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.of(suspended));

        FirebaseSessionRequest req = new FirebaseSessionRequest();
        req.setIdToken("token-suspended");

        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                firebaseAuthService.authenticateFirebaseUser(req, new MockHttpServletRequest(), new MockHttpServletResponse()));

        assertTrue(ex.getMessage().contains("pending activation or disabled"));
    }

    @Test
    @DisplayName("4. Administrator is strictly prohibited from suspending their own account")
    void testAdminCannotSuspendOwnAccount() {
        UUID adminId = UUID.randomUUID();
        UpdateUserStatusRequest req = new UpdateUserStatusRequest("SUSPENDED", "Test self-suspension");

        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                adminService.updateUserStatus(adminId, req, adminId, "Super Admin", "127.0.0.1"));

        assertTrue(ex.getMessage().contains("prohibited from suspending or deactivating their own account"));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("5. Administrator can update other user account status to DISABLED, SUSPENDED, or ACTIVE")
    void testAdminCanUpdateUserStatusToDisabled() {
        UUID targetId = UUID.randomUUID();
        User target = new User();
        target.setId(targetId);
        target.setFullName("Target User");
        target.setEmail("target@civicfix.in");
        target.setAccountStatus("ACTIVE");
        target.setRoles(Set.of(citizenRole));

        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UUID adminId = UUID.randomUUID();
        UpdateUserStatusRequest req = new UpdateUserStatusRequest("DISABLED", "Misconduct violation");

        AdminUserResponse response = adminService.updateUserStatus(targetId, req, adminId, "Municipal Admin", "127.0.0.1");

        assertNotNull(response);
        assertEquals("DISABLED", response.getAccountStatus());
        assertEquals("DISABLED", target.getAccountStatus());
        verify(auditService, times(1)).logAction(
                eq(adminId),
                eq("Municipal Admin"),
                eq("ADMIN"),
                eq("USER_STATUS_UPDATED"),
                eq("USER"),
                eq(targetId.toString()),
                contains("Changed status from ACTIVE to DISABLED"),
                eq("127.0.0.1"),
                eq("SUCCESS")
        );
    }

    @Test
    @DisplayName("6. Account linking strictly rejects unverified Firebase email (Anti-Account-Takeover)")
    void testAccountLinkingRejectsUnverifiedEmail() {
        String uid = "attacker-uid-666";
        String victimEmail = "victim.official@civicfix.gov";

        User victim = new User();
        victim.setId(UUID.randomUUID());
        victim.setEmail(victimEmail);
        victim.setRoles(Set.of(officerRole));

        when(tokenVerifier.verifyIdToken("attacker-token"))
                .thenReturn(new FirebaseTokenClaims(uid, victimEmail, false, "Attacker", Map.of()));
        when(userRepository.findByFirebaseUid(uid)).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase(victimEmail)).thenReturn(Optional.of(victim));

        FirebaseSessionRequest req = new FirebaseSessionRequest();
        req.setIdToken("attacker-token");

        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                firebaseAuthService.authenticateFirebaseUser(req, new MockHttpServletRequest(), new MockHttpServletResponse()));

        assertTrue(ex.getMessage().contains("Firebase email is not verified"));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("7. Account linking rejects duplicate identity when account is already bound to another Firebase UID")
    void testAccountLinkingRejectsDuplicateIdentity() {
        String newUid = "intruder-uid-999";
        String legitimateEmail = "staff@civicfix.gov";

        User existingStaff = new User();
        existingStaff.setId(UUID.randomUUID());
        existingStaff.setEmail(legitimateEmail);
        existingStaff.setFirebaseUid("legitimate-uid-111");
        existingStaff.setRoles(Set.of(officerRole));

        when(tokenVerifier.verifyIdToken("intruder-token"))
                .thenReturn(new FirebaseTokenClaims(newUid, legitimateEmail, true, "Intruder", Map.of()));
        when(userRepository.findByFirebaseUid(newUid)).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase(legitimateEmail)).thenReturn(Optional.of(existingStaff));

        FirebaseSessionRequest req = new FirebaseSessionRequest();
        req.setIdToken("intruder-token");

        ConflictException ex = assertThrows(ConflictException.class, () ->
                firebaseAuthService.authenticateFirebaseUser(req, new MockHttpServletRequest(), new MockHttpServletResponse()));

        assertTrue(ex.getMessage().contains("already linked to a different Firebase identity"));
        verify(userRepository, never()).save(any());
    }
}
