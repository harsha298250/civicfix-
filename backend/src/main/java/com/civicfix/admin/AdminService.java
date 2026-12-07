package com.civicfix.admin;

import com.civicfix.admin.dto.*;
import com.civicfix.audit.AuditLog;
import com.civicfix.audit.AuditLogRepository;
import com.civicfix.audit.AuditService;
import com.civicfix.auth.StaffActivationService;
import com.civicfix.auth.firebase.FirebaseStaffIdentityService;
import com.civicfix.common.exception.BadRequestException;
import com.civicfix.common.exception.ResourceNotFoundException;
import com.civicfix.complaint.ComplaintRepository;
import com.civicfix.complaint.ComplaintStatus;
import com.civicfix.complaint.sla.SlaPolicyRepository;
import com.civicfix.user.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class AdminService {

    private static final Logger log = LoggerFactory.getLogger(AdminService.class);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final ComplaintRepository complaintRepository;
    private final AuditLogRepository auditLogRepository;
    private final AuditService auditService;
    private final PasswordEncoder passwordEncoder;
    private final SlaPolicyRepository slaPolicyRepository;
    private final StaffActivationService staffActivationService;
    private final Environment environment;
    private FirebaseStaffIdentityService firebaseStaffIdentityService;

    @Autowired(required = false)
    public void setFirebaseStaffIdentityService(FirebaseStaffIdentityService firebaseStaffIdentityService) {
        this.firebaseStaffIdentityService = firebaseStaffIdentityService;
    }

    public AdminService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            ComplaintRepository complaintRepository,
            AuditLogRepository auditLogRepository,
            AuditService auditService,
            PasswordEncoder passwordEncoder,
            SlaPolicyRepository slaPolicyRepository
    ) {
        this(userRepository, roleRepository, complaintRepository, auditLogRepository, auditService, passwordEncoder, slaPolicyRepository, null, null);
    }

    @Autowired
    public AdminService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            ComplaintRepository complaintRepository,
            AuditLogRepository auditLogRepository,
            AuditService auditService,
            PasswordEncoder passwordEncoder,
            SlaPolicyRepository slaPolicyRepository,
            @Autowired(required = false) StaffActivationService staffActivationService,
            @Autowired(required = false) Environment environment
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.complaintRepository = complaintRepository;
        this.auditLogRepository = auditLogRepository;
        this.auditService = auditService;
        this.passwordEncoder = passwordEncoder;
        this.slaPolicyRepository = slaPolicyRepository;
        this.staffActivationService = staffActivationService;
        this.environment = environment;
    }

    private static final List<ComplaintStatus> WORKER_ACTIVE_STATUSES =
            List.of(ComplaintStatus.ASSIGNED, ComplaintStatus.IN_PROGRESS, ComplaintStatus.REWORK_REQUESTED);
    private static final List<ComplaintStatus> WORKER_COMPLETED_STATUSES =
            List.of(ComplaintStatus.RESOLUTION_SUBMITTED, ComplaintStatus.PENDING_CITIZEN_CONFIRMATION, ComplaintStatus.RESOLVED);
    private static final List<ComplaintStatus> WORKER_TERMINAL_STATUSES =
            List.of(ComplaintStatus.RESOLVED, ComplaintStatus.REJECTED);

    private Map<UUID, StaffWorkloadSummary> getWorkerWorkloadsBatch(List<UUID> workerIds) {
        Map<UUID, StaffWorkloadSummary> result = new HashMap<>();
        if (complaintRepository == null || workerIds == null || workerIds.isEmpty()) {
            return result;
        }
        List<Object[]> rows = complaintRepository.summarizeWorkerWorkloads(
                workerIds,
                WORKER_ACTIVE_STATUSES,
                ComplaintStatus.ASSIGNED,
                ComplaintStatus.IN_PROGRESS,
                WORKER_COMPLETED_STATUSES,
                WORKER_TERMINAL_STATUSES,
                OffsetDateTime.now()
        );
        if (rows != null && !rows.isEmpty()) {
            for (Object[] row : rows) {
                if (row == null || row.length < 6 || row[0] == null) continue;
                UUID workerId = (UUID) row[0];
                result.put(workerId, new StaffWorkloadSummary(
                        row[1] instanceof Number n ? n.longValue() : 0L,
                        row[2] instanceof Number n ? n.longValue() : 0L,
                        row[3] instanceof Number n ? n.longValue() : 0L,
                        row[4] instanceof Number n ? n.longValue() : 0L,
                        row[5] instanceof Number n ? n.longValue() : 0L
                ));
            }
            return result;
        }
        // Fallback for unit-test mocks that do not stub summarizeWorkerWorkloads
        for (UUID workerId : workerIds) {
            result.put(workerId, getWorkerWorkload(workerId));
        }
        return result;
    }

    private StaffWorkloadSummary getWorkerWorkload(UUID workerId) {
        if (complaintRepository == null || workerId == null) {
            return new StaffWorkloadSummary(0, 0, 0, 0, 0);
        }
        long active = complaintRepository.countByAssignedWorkerIdAndStatusIn(
                workerId, List.of(ComplaintStatus.ASSIGNED, ComplaintStatus.IN_PROGRESS, ComplaintStatus.REWORK_REQUESTED));
        long pending = complaintRepository.countByAssignedWorkerIdAndStatus(workerId, ComplaintStatus.ASSIGNED);
        long inProgress = complaintRepository.countByAssignedWorkerIdAndStatus(workerId, ComplaintStatus.IN_PROGRESS);
        long completed = complaintRepository.countByAssignedWorkerIdAndStatusIn(
                workerId, List.of(ComplaintStatus.RESOLUTION_SUBMITTED, ComplaintStatus.PENDING_CITIZEN_CONFIRMATION, ComplaintStatus.RESOLVED));
        long overdue = complaintRepository.countOverdueByAssignedWorkerId(
                workerId, OffsetDateTime.now());
        return new StaffWorkloadSummary(active, pending, inProgress, completed, overdue);
    }

    /**
     * Paged user directory query with optional role, status, and search filters.
     * Guaranteed never to return password_hash.
     */
    @Transactional(readOnly = true)
    public Page<AdminUserResponse> getUsers(String roleStr, String status, String search, Pageable pageable) {
        RoleName roleName = null;
        if (roleStr != null && !roleStr.isBlank() && !roleStr.equalsIgnoreCase("ALL")) {
            try {
                roleName = RoleName.valueOf(roleStr.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("Invalid role filter: " + roleStr);
            }
        }

        final RoleName targetRole = roleName;
        String searchTrimmed = (search != null && !search.isBlank()) ? search.trim().toLowerCase(Locale.ROOT) : null;
        String statusTrimmed = (status != null && !status.isBlank() && !status.equalsIgnoreCase("ALL"))
                ? status.trim().toLowerCase(Locale.ROOT)
                : null;

        Specification<User> spec = (root, query, cb) -> {
            if (targetRole != null && query.getResultType() != Long.class && query.getResultType() != long.class) {
                query.distinct(true);
            }
            List<Predicate> predicates = new ArrayList<>();
            if (targetRole != null) {
                Join<User, Role> rolesJoin = root.join("roles", JoinType.INNER);
                predicates.add(cb.equal(rolesJoin.get("name"), targetRole));
            }
            if (statusTrimmed != null) {
                predicates.add(cb.equal(cb.lower(cb.coalesce(root.get("accountStatus"), "")), statusTrimmed));
            }
            if (searchTrimmed != null) {
                String pattern = "%" + searchTrimmed + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("fullName"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("email"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("phone"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("ward"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("department"), "")), pattern)
                ));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<User> users = userRepository.findAll(spec, pageable);
        List<UUID> workerIds = users.getContent().stream()
                .filter(u -> u.getRoles() != null && u.getRoles().stream().anyMatch(r -> r.getName() == RoleName.WORKER))
                .map(User::getId)
                .toList();
        Map<UUID, StaffWorkloadSummary> workloadsByWorker = getWorkerWorkloadsBatch(workerIds);

        return users.map(u -> {
            AdminUserResponse resp = AdminUserResponse.fromEntity(u);
            if (u.getRoles() != null && u.getRoles().stream().anyMatch(r -> r.getName() == RoleName.WORKER)) {
                resp.setWorkload(workloadsByWorker.getOrDefault(u.getId(), new StaffWorkloadSummary(0, 0, 0, 0, 0)));
            }
            return resp;
        });
    }

    /**
     * Fetch user profile by UUID without password hash.
     */
    @Transactional(readOnly = true)
    public AdminUserResponse getUserById(UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + id));
        AdminUserResponse resp = AdminUserResponse.fromEntity(user);
        if (user.getRoles() != null && user.getRoles().stream().anyMatch(r -> r.getName() == RoleName.WORKER)) {
            resp.setWorkload(getWorkerWorkload(user.getId()));
        }
        return resp;
    }

    /**
     * Create verified OFFICER or WORKER staff account with a validated temporary password.
     * Writes an immutable audit log row upon creation.
     */
    @Transactional
    public AdminUserResponse createStaff(
            CreateStaffRequest req,
            UUID adminId,
            String adminName,
            String ipAddress
    ) {
        if (req == null) {
            throw new BadRequestException("Request body cannot be null.");
        }

        String targetRole = req.getRole() != null ? req.getRole().trim().toUpperCase() : "";
        if (!targetRole.equals("OFFICER") && !targetRole.equals("WORKER") && !targetRole.equals("SUPERVISOR")) {
            throw new BadRequestException("Staff role must be OFFICER, WORKER, or SUPERVISOR. Received: " + req.getRole());
        }

        RoleName roleName = RoleName.valueOf(targetRole);

        if (userRepository.existsByEmailIgnoreCase(req.getEmail().trim())) {
            throw new BadRequestException("Email address is already in use by another account.");
        }

        if (req.getPhone() != null && !req.getPhone().isBlank() && userRepository.existsByPhone(req.getPhone().trim())) {
            throw new BadRequestException("Phone number is already associated with an existing account.");
        }

        Role role = roleRepository.findByName(roleName)
                .orElseThrow(() -> new BadRequestException("System role definition missing: " + roleName));

        String normalizedEmail = req.getEmail().trim().toLowerCase();
        String initialPassword = (req.getPassword() != null && !req.getPassword().isBlank())
                ? req.getPassword()
                : UUID.randomUUID().toString();

        FirebaseStaffIdentityService.ProvisionResult provisionedIdentity = null;
        if (firebaseStaffIdentityService != null) {
            provisionedIdentity = firebaseStaffIdentityService.provisionStaffIdentity(
                    normalizedEmail,
                    req.getFullName().trim(),
                    initialPassword
            );
        }

        try {
            User user = new User();
            user.setFullName(req.getFullName().trim());
            user.setEmail(normalizedEmail);
            user.setPhone(req.getPhone() != null && !req.getPhone().isBlank() ? req.getPhone().trim() : null);
            if (provisionedIdentity != null && provisionedIdentity.uid() != null) {
                user.setFirebaseUid(provisionedIdentity.uid());
            }

            user.setPasswordHash(passwordEncoder.encode(initialPassword));

            user.setDepartment(req.getDepartment() != null ? req.getDepartment().trim() : "Municipal Operations");
            user.setWard(req.getWard() != null ? req.getWard().trim() : "Headquarters");
            user.setAccountStatus(staffActivationService != null ? "PENDING_ACTIVATION" : "ACTIVE");
            user.setTrustScore(100);
            user.setRoles(Set.of(role));

            User saved = userRepository.save(user);

            // Append-only audit log
            auditService.logAction(
                    adminId,
                    adminName,
                    "ADMIN",
                    "STAFF_CREATED",
                    "USER",
                    saved.getId().toString(),
                    String.format("Provisioned new %s account for %s (%s).", targetRole, saved.getFullName(), saved.getEmail()),
                    ipAddress,
                    "SUCCESS"
            );

            log.info("Administrator {} successfully provisioned new {} staff account ID: {}", adminName, targetRole, saved.getId());
            AdminUserResponse response = AdminUserResponse.fromEntity(saved);

            if (staffActivationService != null) {
                User adminUser = adminId != null ? userRepository.findById(adminId).orElse(null) : null;
                String rawToken = staffActivationService.createActivationToken(saved, adminUser);
                if (environment != null && Arrays.stream(environment.getActiveProfiles())
                        .anyMatch(p -> p.equalsIgnoreCase("dev") || p.equalsIgnoreCase("test"))) {
                    response.setActivationToken(rawToken);
                }
            }

            return response;
        } catch (RuntimeException ex) {
            if (provisionedIdentity != null && provisionedIdentity.newlyCreated() && firebaseStaffIdentityService != null) {
                firebaseStaffIdentityService.deleteIdentityQuietly(provisionedIdentity.uid());
            }
            throw ex;
        }
    }

    /**
     * Update user account status (ACTIVE or SUSPENDED).
     * Rule: An administrator cannot suspend their own account.
     */
    @Transactional
    public AdminUserResponse updateUserStatus(
            UUID targetUserId,
            UpdateUserStatusRequest req,
            UUID adminId,
            String adminName,
            String ipAddress
    ) {
        if (targetUserId == null) {
            throw new BadRequestException("Target user ID cannot be null.");
        }

        if (adminId != null && targetUserId.equals(adminId)) {
            throw new BadRequestException("Administrators are prohibited from suspending or deactivating their own account.");
        }

        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + targetUserId));

        String oldStatus = target.getAccountStatus();
        String newStatus = req.getStatus().trim().toUpperCase();

        target.setAccountStatus(newStatus);
        User updated = userRepository.save(target);

        // Write immutable audit log
        auditService.logAction(
                adminId,
                adminName,
                "ADMIN",
                "USER_STATUS_UPDATED",
                "USER",
                target.getId().toString(),
                String.format("Changed status from %s to %s for %s (%s). Reason: %s",
                        oldStatus, newStatus, target.getFullName(), target.getEmail(),
                        req.getReason() != null ? req.getReason() : "Administrative policy enforcement"),
                ipAddress,
                "SUCCESS"
        );

        log.info("Administrator {} updated user {} status from {} to {}", adminName, targetUserId, oldStatus, newStatus);
        return AdminUserResponse.fromEntity(updated);
    }

    /**
     * Paged query of tamper-evident system audit logs with optional filters.
     */
    @Transactional(readOnly = true)
    public Page<AdminAuditLogResponse> getAuditLogs(
            String action,
            String actor,
            OffsetDateTime startDate,
            OffsetDateTime endDate,
            Pageable pageable
    ) {
        String actionTrimmed = (action != null && !action.isBlank() && !action.equalsIgnoreCase("ALL"))
                ? action.trim().toLowerCase(Locale.ROOT)
                : null;
        String actorTrimmed = (actor != null && !actor.isBlank()) ? actor.trim().toLowerCase(Locale.ROOT) : null;

        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (actionTrimmed != null) {
                predicates.add(cb.equal(cb.lower(root.get("action")), actionTrimmed));
            }
            if (actorTrimmed != null) {
                String pattern = "%" + actorTrimmed + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("actorName"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("actorRole"), "")), pattern)
                ));
            }
            if (startDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), startDate));
            }
            if (endDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), endDate));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        int safePage = Math.max(0, pageable.getPageNumber());
        int safeSize = Math.min(Math.max(1, pageable.getPageSize()), 50);
        Pageable sortedPageable = pageable.getSort().isSorted()
                ? PageRequest.of(safePage, safeSize, pageable.getSort())
                : PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<AuditLog> logs = auditLogRepository.findAll(spec, sortedPageable);
        return logs.map(AdminAuditLogResponse::fromEntity);
    }

    /**
     * Real-time metrics computed directly from database records without arbitrary hardcoded offsets.
     */
    @Transactional(readOnly = true)
    public DashboardSummaryResponse getDashboardSummary() {
        // Users by Role
        Map<String, Long> usersByRole = new LinkedHashMap<>();
        for (RoleName r : RoleName.values()) {
            usersByRole.put(r.name(), userRepository.countByRoleName(r));
        }

        // Complaints by Status
        Map<String, Long> complaintsByStatus = new LinkedHashMap<>();
        for (ComplaintStatus cs : ComplaintStatus.values()) {
            complaintsByStatus.put(cs.name(), complaintRepository.countByStatus(cs));
        }

        long totalUsers = userRepository.count();
        long totalComplaints = complaintRepository.count();
        long pendingApprovalCount = userRepository.countByAccountStatusIgnoreCase("PENDING_APPROVAL");
        long auditEvents24h = auditLogRepository.countByCreatedAtAfter(OffsetDateTime.now().minusHours(24));

        return new DashboardSummaryResponse(
                usersByRole,
                complaintsByStatus,
                auditEvents24h,
                totalUsers,
                totalComplaints,
                pendingApprovalCount
        );
    }

    /**
     * Retrieve live SLA policy matrix across all categories and priorities from PostgreSQL.
     */
    @Transactional(readOnly = true)
    public List<SlaPolicyResponse> getSlaPolicies() {
        return slaPolicyRepository.findAll(
                Sort.by("category").ascending().and(Sort.by("priority").ascending())
        ).stream().map(SlaPolicyResponse::fromEntity).toList();
    }
}

