package com.civicfix.gis;

import com.civicfix.common.exception.ForbiddenException;
import com.civicfix.complaint.Complaint;
import com.civicfix.complaint.ComplaintPriority;
import com.civicfix.complaint.ComplaintRepository;
import com.civicfix.complaint.ComplaintService;
import com.civicfix.complaint.ComplaintStatus;
import com.civicfix.complaint.dto.WorkerRecommendationResponse;
import com.civicfix.gis.dto.HotspotClusterResponse;
import com.civicfix.gis.dto.WardValidationResult;
import com.civicfix.security.UserPrincipal;
import com.civicfix.user.Role;
import com.civicfix.user.RoleName;
import com.civicfix.user.User;
import com.civicfix.user.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Phase 4: GIS & Location Intelligence Security and Recommendation Tests")
class GisPhase4SecurityTest {

    private GisService gisService;
    private ComplaintRepository mockComplaintRepo;
    private UserRepository mockUserRepo;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private UserPrincipal citizenPrincipal;
    private UserPrincipal officerPrincipal;
    private UserPrincipal supervisorPrincipal;

    @BeforeEach
    void setUp() {
        mockComplaintRepo = mock(ComplaintRepository.class);
        mockUserRepo = mock(UserRepository.class);

        // Fast deterministic unit test initialization (rate limiter disabled)
        gisService = new GisService(objectMapper, null, mockComplaintRepo, false, 0, 0, 0);

        // Citizen
        User citizenUser = new User();
        citizenUser.setId(UUID.randomUUID());
        citizenUser.setRoles(Set.of(new Role(RoleName.CITIZEN)));
        citizenPrincipal = new UserPrincipal(citizenUser);

        // Officer
        User officerUser = new User();
        officerUser.setId(UUID.randomUUID());
        officerUser.setRoles(Set.of(new Role(RoleName.OFFICER)));
        officerPrincipal = new UserPrincipal(officerUser);

        // Supervisor
        User supervisorUser = new User();
        supervisorUser.setId(UUID.randomUUID());
        supervisorUser.setRoles(Set.of(new Role(RoleName.SUPERVISOR)));
        supervisorPrincipal = new UserPrincipal(supervisorUser);
    }

    @Test
    @DisplayName("Hotspot K-Anonymity: Public users do not see clusters with fewer than 5 complaints (tests 1, 2, 3, 4 suppressed; 5 visible)")
    void testHotspotsKAnonymity_PublicSuppressed() {
        for (int clusterSize = 1; clusterSize <= 4; clusterSize++) {
            List<Complaint> complaints = new ArrayList<>();
            for (int i = 0; i < clusterSize; i++) {
                Complaint c = new Complaint();
                c.setId(UUID.randomUUID());
                c.setLatitude(BigDecimal.valueOf(13.0827));
                c.setLongitude(BigDecimal.valueOf(80.2707));
                c.setCategory("ROADS");
                c.setPriority(ComplaintPriority.HIGH);
                c.setStatus(ComplaintStatus.SUBMITTED);
                complaints.add(c);
            }

            when(mockComplaintRepo.findActiveComplaintsInSpatialBounds(anyList(), any(), any(), any(), any(), any()))
                    .thenReturn(complaints);

            // Public/citizen request must return 0 clusters for sizes 1..4
            List<HotspotClusterResponse> citizenResults = gisService.getHotspotClusters(
                    BigDecimal.valueOf(13.0), BigDecimal.valueOf(13.1),
                    BigDecimal.valueOf(80.2), BigDecimal.valueOf(80.3),
                    30, null, 50, citizenPrincipal);

            assertEquals(0, citizenResults.size(), "Clusters with " + clusterSize + " complaints must be suppressed for public/citizen callers (k-anonymity >= 5)");

            // Officer request sees the cluster even when small
            List<HotspotClusterResponse> officerResults = gisService.getHotspotClusters(
                    BigDecimal.valueOf(13.0), BigDecimal.valueOf(13.1),
                    BigDecimal.valueOf(80.2), BigDecimal.valueOf(80.3),
                    30, null, 50, officerPrincipal);

            assertEquals(1, officerResults.size(), "Municipal staff should see the cluster for operational dispatch");
            assertEquals(clusterSize, officerResults.get(0).getComplaintCount());
        }

        // Test cluster containing exactly 5 complaints (must be visible to public)
        List<Complaint> fiveComplaints = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Complaint c = new Complaint();
            c.setId(UUID.randomUUID());
            c.setLatitude(BigDecimal.valueOf(13.0827));
            c.setLongitude(BigDecimal.valueOf(80.2707));
            c.setCategory("ROADS");
            c.setPriority(ComplaintPriority.MEDIUM);
            c.setStatus(ComplaintStatus.SUBMITTED);
            fiveComplaints.add(c);
        }

        when(mockComplaintRepo.findActiveComplaintsInSpatialBounds(anyList(), any(), any(), any(), any(), any()))
                .thenReturn(fiveComplaints);

        List<HotspotClusterResponse> citizenResultsAt5 = gisService.getHotspotClusters(
                BigDecimal.valueOf(13.0), BigDecimal.valueOf(13.1),
                BigDecimal.valueOf(80.2), BigDecimal.valueOf(80.3),
                30, null, 50, citizenPrincipal);

        assertEquals(1, citizenResultsAt5.size(), "Cluster with exactly 5 complaints must be visible to public/citizen callers");
        assertEquals(5, citizenResultsAt5.get(0).getComplaintCount());
    }

    @Test
    @DisplayName("Hotspot Severity Score Calculation: Weights volume, critical, and high priorities correctly")
    void testHotspotSeverityScoreCalculation() {
        List<Complaint> complaints = new ArrayList<>();

        // 3 complaints in Anna Nagar (meets k-anonymity)
        // 1 Critical, 1 High, 1 Medium
        Complaint c1 = new Complaint();
        c1.setId(UUID.randomUUID());
        c1.setLatitude(BigDecimal.valueOf(13.0850));
        c1.setLongitude(BigDecimal.valueOf(80.2100));
        c1.setCategory("ROADS");
        c1.setPriority(ComplaintPriority.CRITICAL);
        c1.setStatus(ComplaintStatus.SUBMITTED);
        complaints.add(c1);

        Complaint c2 = new Complaint();
        c2.setId(UUID.randomUUID());
        c2.setLatitude(BigDecimal.valueOf(13.0851));
        c2.setLongitude(BigDecimal.valueOf(80.2101));
        c2.setCategory("ROADS");
        c2.setPriority(ComplaintPriority.HIGH);
        c2.setStatus(ComplaintStatus.ASSIGNED);
        complaints.add(c2);

        Complaint c3 = new Complaint();
        c3.setId(UUID.randomUUID());
        c3.setLatitude(BigDecimal.valueOf(13.0852));
        c3.setLongitude(BigDecimal.valueOf(80.2102));
        c3.setCategory("LIGHTING");
        c3.setPriority(ComplaintPriority.MEDIUM);
        c3.setStatus(ComplaintStatus.IN_PROGRESS);
        complaints.add(c3);

        when(mockComplaintRepo.findActiveComplaintsInSpatialBounds(anyList(), any(), any(), any(), any(), any()))
                .thenReturn(complaints);

        List<HotspotClusterResponse> results = gisService.getHotspotClusters(
                null, null, null, null, 30, null, 50, officerPrincipal);

        assertEquals(1, results.size());
        HotspotClusterResponse cluster = results.get(0);
        assertEquals(3, cluster.getComplaintCount());
        assertEquals(1, cluster.getCriticalCount());
        assertEquals(1, cluster.getHighCount());

        // Expected score: 3 * 1.0 (count) + 1 * 3.0 (critical) + 1 * 1.5 (high) = 7.5
        assertEquals(7.5, cluster.getSeverityScore(), 0.01);
    }

    @Test
    @DisplayName("Boundary Validation: Point outside Tamil Nadu state is rejected with OUTSIDE_BOUNDS")
    void testBoundary_OutsideTamilNadu() {
        // Coordinates in Bengaluru, Karnataka (Lat 12.9716, Lng 77.5946)
        WardValidationResult result = gisService.validateWardContainment(
                BigDecimal.valueOf(12.9716), BigDecimal.valueOf(77.5946), "Ward 10");
        assertFalse(Boolean.TRUE.equals(result.getInsideState()), "Location in Bengaluru must not be inside Tamil Nadu");
        assertEquals("OUTSIDE_BOUNDS", result.getStatus());
        assertNotNull(result.getDistanceMeters(), "Distance to boundary must be provided");
        assertTrue(result.getDistanceMeters() > 0.0, "Distance to boundary must be positive");
    }

    @Test
    @DisplayName("Worker Recommendation Engine: Citizen access is forbidden")
    void testWorkerRecommendation_CitizenForbidden() {
        ComplaintService complaintService = new ComplaintService(
                mockComplaintRepo, null, null, null, mockUserRepo, null, null
        );

        assertThrows(ForbiddenException.class, () ->
                complaintService.getRecommendedWorkers("comp-123", citizenPrincipal));
    }

    @Test
    @DisplayName("Worker Recommendation Engine: Multi-factor advisory ranking ranks suitable technician first")
    void testWorkerRecommendation_AdvisoryRanking() {
        ComplaintService complaintService = new ComplaintService(
                mockComplaintRepo, null, null, null, mockUserRepo, null, null
        );

        UUID compId = UUID.randomUUID();
        Complaint complaint = new Complaint();
        complaint.setId(compId);
        complaint.setReferenceId("GCC-2026-W08-001");
        complaint.setWard("Ward 08");
        complaint.setCategory("ROADS");
        complaint.setLatitude(BigDecimal.valueOf(13.0850));
        complaint.setLongitude(BigDecimal.valueOf(80.2100));

        when(mockComplaintRepo.findById(compId)).thenReturn(Optional.of(complaint));
        when(mockComplaintRepo.findByIdOrReferenceId(any(), any())).thenReturn(Optional.of(complaint));

        // Worker A: Active, matching ward (Ward 08), matching dept (ROADS), 0 active workload
        User workerA = new User();
        workerA.setId(UUID.randomUUID());
        workerA.setFullName("Karthik Raman");
        workerA.setEmail("karthik@gcc.gov.in");
        workerA.setAccountStatus("ACTIVE");
        workerA.setWard("Ward 08");
        workerA.setDepartment("ROADS");
        workerA.setRoles(Set.of(new Role(RoleName.WORKER)));

        // Worker B: Active, matching ward (Ward 08), different dept (HEALTH), 3 active tasks
        User workerB = new User();
        workerB.setId(UUID.randomUUID());
        workerB.setFullName("Suresh Kumar");
        workerB.setEmail("suresh@gcc.gov.in");
        workerB.setAccountStatus("ACTIVE");
        workerB.setWard("Ward 08");
        workerB.setDepartment("HEALTH");
        workerB.setRoles(Set.of(new Role(RoleName.WORKER)));

        // Worker C: Suspended (hard disqualification)
        User workerC = new User();
        workerC.setId(UUID.randomUUID());
        workerC.setFullName("Inactive Tech");
        workerC.setEmail("inactive@gcc.gov.in");
        workerC.setAccountStatus("SUSPENDED");
        workerC.setWard("Ward 08");
        workerC.setRoles(Set.of(new Role(RoleName.WORKER)));

        // Worker D: Different ward without cross-ward access (hard disqualification)
        User workerD = new User();
        workerD.setId(UUID.randomUUID());
        workerD.setFullName("Other Ward Tech");
        workerD.setEmail("other@gcc.gov.in");
        workerD.setAccountStatus("ACTIVE");
        workerD.setWard("Ward 150");
        workerD.setRoles(Set.of(new Role(RoleName.WORKER)));

        when(mockUserRepo.findActiveUsersByRoleName(RoleName.WORKER)).thenReturn(List.of(workerA, workerB, workerC, workerD));
        when(mockComplaintRepo.countByAssignedWorkerIdAndStatusIn(eq(workerA.getId()), any())).thenReturn(0L);
        when(mockComplaintRepo.countByAssignedWorkerIdAndStatusIn(eq(workerB.getId()), any())).thenReturn(3L);

        List<WorkerRecommendationResponse> recommendations = complaintService.getRecommendedWorkers(compId.toString(), officerPrincipal);

        // Suspended and out-of-ward workers must be excluded
        assertEquals(2, recommendations.size(), "Only active workers matching ward/clearance should be recommended");

        // Worker A must be top-ranked due to department match and low workload
        WorkerRecommendationResponse topRec = recommendations.get(0);
        assertEquals(workerA.getId(), topRec.getWorkerId());
        assertTrue(topRec.isDepartmentMatch());
        assertTrue(topRec.isWardMatch());
        assertTrue(topRec.getRecommendationScore() > recommendations.get(1).getRecommendationScore());
    }
}
