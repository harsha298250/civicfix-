package com.civicfix.supervisor;

import com.civicfix.auth.dto.FirebaseSessionRequest;
import com.civicfix.auth.firebase.FirebaseAuthService;
import com.civicfix.auth.firebase.FirebaseTokenClaims;
import com.civicfix.auth.firebase.FirebaseTokenVerifier;
import com.civicfix.common.exception.ConflictException;
import com.civicfix.common.exception.ForbiddenException;
import com.civicfix.common.exception.GlobalExceptionHandler;
import com.civicfix.security.UserPrincipal;
import com.civicfix.security.ratelimit.ClientIpResolver;
import com.civicfix.supervisor.dto.SupervisorWorkerResponse;
import com.civicfix.user.Role;
import com.civicfix.user.RoleName;
import com.civicfix.user.RoleRepository;
import com.civicfix.user.User;
import com.civicfix.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PostDeploymentRepairTest {

    private User buildUser(RoleName roleName, String department) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setFullName(roleName.name() + " Test");
        u.setEmail(roleName.name().toLowerCase() + "@civicfix.gov");
        u.setPasswordHash("hashed");
        u.setAccountStatus("ACTIVE");
        u.setDepartment(department);
        u.setRoles(Set.of(new Role(roleName)));
        return u;
    }

    private UserRepository stubUserRepository(List<User> workers, boolean phoneExists) {
        return (UserRepository) Proxy.newProxyInstance(
                UserRepository.class.getClassLoader(),
                new Class<?>[]{UserRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findActiveUsersByRoleName", "findActiveUsersByRoleNameAndDepartment" -> workers;
                    case "findByFirebaseUid", "findByEmailIgnoreCase" -> Optional.empty();
                    case "existsByPhone" -> phoneExists;
                    default -> null;
                }
        );
    }

    private RoleRepository stubRoleRepository() {
        return (RoleRepository) Proxy.newProxyInstance(
                RoleRepository.class.getClassLoader(),
                new Class<?>[]{RoleRepository.class},
                (proxy, method, args) -> "findByName".equals(method.getName())
                        ? Optional.of(new Role(RoleName.CITIZEN))
                        : null
        );
    }

    @Test
    void officerWithNullOrDifferentDepartmentCanQueryWorkersWithoutForbiddenOr500() {
        User worker = buildUser(RoleName.WORKER, "Roads & Infrastructure");
        SupervisorService service = new SupervisorService(
                null,
                stubUserRepository(List.of(worker), false),
                null,
                null
        );

        UserPrincipal officerNoDept = new UserPrincipal(buildUser(RoleName.OFFICER, null));
        List<SupervisorWorkerResponse> allWorkers = service.getActiveWorkers(officerNoDept, null);
        assertEquals(1, allWorkers.size());

        List<SupervisorWorkerResponse> filteredWorkers = service.getActiveWorkers(officerNoDept, "Roads & Infrastructure");
        assertEquals(1, filteredWorkers.size());
    }

    @Test
    void supervisorWithoutCrossDeptRemainsScopedToOwnDepartment() {
        User worker = buildUser(RoleName.WORKER, "Water & Sanitation");
        SupervisorService service = new SupervisorService(
                null,
                stubUserRepository(List.of(worker), false),
                null,
                null
        );

        UserPrincipal supervisor = new UserPrincipal(buildUser(RoleName.SUPERVISOR, "Water & Sanitation"));
        assertEquals(1, service.getActiveWorkers(supervisor, null).size());
        assertThrows(ForbiddenException.class, () -> service.getActiveWorkers(supervisor, "Roads & Infrastructure"));

        UserPrincipal citizen = new UserPrincipal(buildUser(RoleName.CITIZEN, null));
        assertThrows(ForbiddenException.class, () -> service.getActiveWorkers(citizen, null));
    }

    @Test
    void duplicatePhoneThrowsExplicitPhoneConflictMessage() {
        FirebaseTokenVerifier verifier = idToken -> new FirebaseTokenClaims("uid-1", "newcitizen@example.com", true, "New Citizen", Map.of());
        FirebaseAuthService authService = new FirebaseAuthService(
                stubUserRepository(List.of(), true),
                stubRoleRepository(),
                new BCryptPasswordEncoder(),
                null,
                verifier,
                new ClientIpResolver(false)
        );

        FirebaseSessionRequest req = new FirebaseSessionRequest();
        req.setIdToken("valid-token");
        req.setName("New Citizen");
        req.setPhone("+919876543210");

        ConflictException ex = assertThrows(ConflictException.class,
                () -> authService.authenticateFirebaseUser(req, null, null));
        assertTrue(ex.getMessage().contains("phone number already exists"));
    }

    @Test
    void globalExceptionHandlerIncludesRequestIdForDiagnostics() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MDC.put("requestId", "req-repair-test-123");
        try {
            ResponseEntity<Map<String, Object>> response =
                    handler.handleGeneralException(new RuntimeException("Simulated DB failure"), null);
            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
            assertNotNull(response.getBody());
            assertEquals("req-repair-test-123", response.getBody().get("requestId"));
        } finally {
            MDC.remove("requestId");
        }
    }
}
