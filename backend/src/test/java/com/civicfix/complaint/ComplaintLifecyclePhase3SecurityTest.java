package com.civicfix.complaint;

import com.civicfix.audit.AuditService;
import com.civicfix.common.exception.BadRequestException;
import com.civicfix.common.exception.ConflictException;
import com.civicfix.common.exception.ForbiddenException;
import com.civicfix.complaint.dto.*;
import com.civicfix.complaint.sla.SlaService;
import com.civicfix.security.UserPrincipal;
import com.civicfix.storage.StorageService;
import com.civicfix.user.Role;
import com.civicfix.user.RoleName;
import com.civicfix.user.User;
import com.civicfix.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("CivicFix Phase 3 — Complaint Lifecycle, Priority Governance & Feedback Security Tests")
class ComplaintLifecyclePhase3SecurityTest {

    @Mock
    private ComplaintRepository complaintRepository;

    @Mock
    private ComplaintStatusHistoryRepository historyRepository;

    @Mock
    private ComplaintPhotoRepository photoRepository;

    @Mock
    private ResolutionEvidenceRepository evidenceRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private StorageService storageService;

    @Mock
    private SlaService slaService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private ComplaintService complaintService;

    private User citizen;
    private User otherCitizen;
    private User officerWard8;
    private User officerWard4;
    private User admin;
    private User worker;

    private UserPrincipal citizenPrincipal;
    private UserPrincipal otherCitizenPrincipal;
    private UserPrincipal officerWard8Principal;
    private UserPrincipal officerWard4Principal;
    private UserPrincipal adminPrincipal;
    private UserPrincipal workerPrincipal;

    private Role citizenRole;
    private Role officerRole;
    private Role adminRole;
    private Role workerRole;

    @BeforeEach
    void setUp() {
        citizenRole = new Role(RoleName.CITIZEN);
        officerRole = new Role(RoleName.OFFICER);
        adminRole = new Role(RoleName.ADMIN);
        workerRole = new Role(RoleName.WORKER);

        citizen = new User();
        citizen.setId(UUID.randomUUID());
        citizen.setFullName("Arun Kumar");
        citizen.setEmail("arun.k@citizen.in");
        citizen.setRoles(Set.of(citizenRole));
        citizen.setEmailVerified(true);
        citizen.setAccountStatus("ACTIVE");

        otherCitizen = new User();
        otherCitizen.setId(UUID.randomUUID());
        otherCitizen.setFullName("Suresh Raina");
        otherCitizen.setEmail("suresh.r@citizen.in");
        otherCitizen.setRoles(Set.of(citizenRole));
        otherCitizen.setEmailVerified(true);
        otherCitizen.setAccountStatus("ACTIVE");

        officerWard8 = new User();
        officerWard8.setId(UUID.randomUUID());
        officerWard8.setFullName("Kavitha Officer");
        officerWard8.setEmail("kavitha@corp.gov.in");
        officerWard8.setRoles(Set.of(officerRole));
        officerWard8.setWard("Ward 08, Anna Nagar");
        officerWard8.setEmailVerified(true);
        officerWard8.setAccountStatus("ACTIVE");

        officerWard4 = new User();
        officerWard4.setId(UUID.randomUUID());
        officerWard4.setFullName("Deepak Officer");
        officerWard4.setEmail("deepak@corp.gov.in");
        officerWard4.setRoles(Set.of(officerRole));
        officerWard4.setWard("Ward 04, T Nagar");
        officerWard4.setEmailVerified(true);
        officerWard4.setAccountStatus("ACTIVE");

        admin = new User();
        admin.setId(UUID.randomUUID());
        admin.setFullName("Priya Admin");
        admin.setEmail("priya.admin@civicfix.gov");
        admin.setRoles(Set.of(adminRole));
        admin.setEmailVerified(true);
        admin.setAccountStatus("ACTIVE");

        worker = new User();
        worker.setId(UUID.randomUUID());
        worker.setFullName("Mani Technician");
        worker.setEmail("mani.w@civicfix.gov");
        worker.setRoles(Set.of(workerRole));
        worker.setEmailVerified(true);
        worker.setAccountStatus("ACTIVE");

        citizenPrincipal = new UserPrincipal(citizen);
        otherCitizenPrincipal = new UserPrincipal(otherCitizen);
        officerWard8Principal = new UserPrincipal(officerWard8);
        officerWard4Principal = new UserPrincipal(officerWard4);
        adminPrincipal = new UserPrincipal(admin);
        workerPrincipal = new UserPrincipal(worker);

        complaintService = new ComplaintService(
                complaintRepository,
                historyRepository,
                evidenceRepository,
                photoRepository,
                userRepository,
                auditService,
                storageService,
                null,
                eventPublisher,
                slaService,
                null
        );
    }

    private Complaint createBaseComplaint(String ward, User owner) {
        Complaint c = new Complaint();
        c.setId(UUID.randomUUID());
        c.setReferenceId("CF-2026-10001");
        c.setTitle("Damaged Stormwater Drain");
        c.setDescription("Overflowing drain causing waterlogging.");
        c.setCategory("Drainage");
        c.setWard(ward);
        c.setAddress("4th Cross Street, " + ward);
        c.setLatitude(new BigDecimal("13.0827000"));
        c.setLongitude(new BigDecimal("80.2707000"));
        c.setCitizen(owner);
        c.setStatus(ComplaintStatus.SUBMITTED);
        c.setPriority(ComplaintPriority.MEDIUM);
        c.setVersion(1L);
        return c;
    }

    // ==========================================
    // 1. PRIORITY GOVERNANCE TESTS
    // ==========================================

    @Test
    @DisplayName("Priority Governance: Citizen cannot set official priority to CRITICAL; defaults to MEDIUM and preserves citizen requested")
    void testCitizenSubmission_PriorityGovernance_DefaultsToMedium() {
        when(userRepository.findById(citizen.getId())).thenReturn(Optional.of(citizen));
        when(complaintRepository.findByReferenceIdIgnoreCase(anyString())).thenReturn(Optional.empty());

        ArgumentCaptor<Complaint> captor = ArgumentCaptor.forClass(Complaint.class);
        when(complaintRepository.save(captor.capture())).thenAnswer(inv -> {
            Complaint savedComplaint = inv.getArgument(0);
            savedComplaint.setId(UUID.randomUUID());
            return savedComplaint;
        });

        CreateComplaintRequest req = new CreateComplaintRequest();
        req.setTitle("Severe Pothole Cluster");
        req.setDescription("Dangerous deep potholes on main transit corridor.");
        req.setCategory("Roads");
        req.setWard("Ward 08, Anna Nagar");
        req.setAddress("2nd Avenue");
        req.setPriority(ComplaintPriority.CRITICAL); // Citizen requests CRITICAL

        complaintService.createComplaint(req, citizenPrincipal, "127.0.0.1");

        Complaint saved = captor.getValue();
        assertEquals(ComplaintPriority.MEDIUM, saved.getPriority(), "Official municipal priority must default to MEDIUM for citizen submission");
        assertEquals(ComplaintPriority.CRITICAL, saved.getCitizenRequestedPriority(), "Citizen requested priority must be preserved");
        assertTrue("CITIZEN_DEFAULT".equals(saved.getFinalPrioritySource()) || "RULE_ENGINE".equals(saved.getFinalPrioritySource()));
    }

    @Test
    @DisplayName("Priority Governance: Municipal staff can update priority within ward and recalculate SLA")
    void testOfficer_UpdatePriority_WithinWard_Success() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(userRepository.findById(officerWard8.getId())).thenReturn(Optional.of(officerWard8));
        when(complaintRepository.save(any(Complaint.class))).thenAnswer(inv -> inv.getArgument(0));
        when(slaService.computeSlaDueAt(anyString(), eq(ComplaintPriority.HIGH), any())).thenReturn(OffsetDateTime.now().plusDays(2));

        UpdatePriorityRequest req = new UpdatePriorityRequest(ComplaintPriority.HIGH, "School zone safety hazard verified", 1L);

        ComplaintResponse response = complaintService.updatePriority(c.getId().toString(), req, officerWard8Principal, "127.0.0.1");

        assertEquals(ComplaintPriority.HIGH.name(), response.getPriority());
        assertEquals("MANUAL_MUNICIPAL", c.getFinalPrioritySource());
        verify(auditService).logAction(eq(officerWard8.getId()), eq("Kavitha Officer"), eq("ROLE_OFFICER"), eq("UPDATE_PRIORITY"), eq("COMPLAINT"), eq(c.getId().toString()), contains("School zone safety hazard"), eq("127.0.0.1"), eq("SUCCESS"));
    }

    @Test
    @DisplayName("Priority Governance: Officer from Ward 04 is forbidden from updating Ward 08 priority")
    void testOfficer_UpdatePriority_CrossWard_Forbidden() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));

        UpdatePriorityRequest req = new UpdatePriorityRequest(ComplaintPriority.CRITICAL, "Emergency update", 1L);

        assertThrows(ForbiddenException.class, () ->
                complaintService.updatePriority(c.getId().toString(), req, officerWard4Principal, "127.0.0.1")
        );
        verify(complaintRepository, never()).save(any());
    }

    @Test
    @DisplayName("Priority Governance: Citizen is forbidden from calling updatePriority")
    void testCitizen_UpdatePriority_Forbidden() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);

        UpdatePriorityRequest req = new UpdatePriorityRequest(ComplaintPriority.CRITICAL, "Attempted escalation", 1L);

        assertThrows(ForbiddenException.class, () ->
                complaintService.updatePriority(c.getId().toString(), req, citizenPrincipal, "127.0.0.1")
        );
    }

    @Test
    @DisplayName("Priority Governance: Terminal complaint priority modification rejected")
    void testTerminalComplaint_UpdatePriority_Rejected() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setStatus(ComplaintStatus.CLOSED);
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(userRepository.findById(officerWard8Principal.getId())).thenReturn(Optional.of(officerWard8));

        UpdatePriorityRequest req = new UpdatePriorityRequest(ComplaintPriority.HIGH, "Post-closure adjustment", 1L);

        assertThrows(BadRequestException.class, () ->
                complaintService.updatePriority(c.getId().toString(), req, officerWard8Principal, "127.0.0.1")
        );
    }

    // ==========================================
    // 2. CITIZEN FEEDBACK & SATISFACTION TESTS
    // ==========================================

    @Test
    @DisplayName("Feedback: Owning citizen confirms resolution and submits 5-star rating with comments")
    void testOwningCitizen_ConfirmResolution_WithRatingAndComments() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setStatus(ComplaintStatus.PENDING_CITIZEN_CONFIRMATION);
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(userRepository.findById(citizen.getId())).thenReturn(Optional.of(citizen));
        when(complaintRepository.save(any(Complaint.class))).thenAnswer(inv -> inv.getArgument(0));

        ConfirmResolutionRequest req = new ConfirmResolutionRequest(1L, "Looks great", 5, "Road resurfacing was fast and clean.");

        ComplaintResponse response = complaintService.confirmResolution(c.getId().toString(), req, citizenPrincipal, "127.0.0.1");

        assertEquals(ComplaintStatus.RESOLVED.name(), response.getStatus());
        assertEquals(5, response.getSatisfactionRating());
        assertEquals("Road resurfacing was fast and clean.", response.getFeedbackComments());
        assertNotNull(response.getConfirmedAt());
        assertNotNull(response.getFeedbackSubmittedAt());
    }

    @Test
    @DisplayName("Feedback: Standalone feedback submission on RESOLVED complaint by owning citizen")
    void testOwningCitizen_SubmitFeedback_Standalone_Success() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setStatus(ComplaintStatus.RESOLVED);
        c.setConfirmedAt(OffsetDateTime.now().minusDays(1));
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(userRepository.findById(citizen.getId())).thenReturn(Optional.of(citizen));
        when(complaintRepository.save(any(Complaint.class))).thenAnswer(inv -> inv.getArgument(0));

        SubmitFeedbackRequest req = new SubmitFeedbackRequest(4, "Good job, but took slightly longer than expected.", 1L);

        ComplaintResponse response = complaintService.submitFeedback(c.getId().toString(), req, citizenPrincipal, "127.0.0.1");

        assertEquals(4, response.getSatisfactionRating());
        assertEquals("Good job, but took slightly longer than expected.", response.getFeedbackComments());
        verify(auditService).logAction(eq(citizen.getId()), eq("Arun Kumar"), eq("CITIZEN"), eq("SUBMIT_FEEDBACK"), eq("COMPLAINT"), eq(c.getId().toString()), contains("4/5 stars"), eq("127.0.0.1"), eq("SUCCESS"));
    }

    @Test
    @DisplayName("Feedback: Non-owning citizen cannot submit feedback on another citizen's complaint")
    void testNonOwningCitizen_SubmitFeedback_Forbidden() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setStatus(ComplaintStatus.RESOLVED);
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));

        SubmitFeedbackRequest req = new SubmitFeedbackRequest(5, "Unauthorized review", 1L);

        assertThrows(ForbiddenException.class, () ->
                complaintService.submitFeedback(c.getId().toString(), req, otherCitizenPrincipal, "127.0.0.1")
        );
        verify(complaintRepository, never()).save(any());
    }

    @Test
    @DisplayName("Feedback: Duplicate feedback submission rejected with ConflictException")
    void testDuplicateFeedback_ConflictRejected() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setStatus(ComplaintStatus.RESOLVED);
        c.setSatisfactionRating(5);
        c.setFeedbackComments("Already rated 5 stars");
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));

        SubmitFeedbackRequest req = new SubmitFeedbackRequest(3, "Attempting to change rating", 1L);

        assertThrows(ConflictException.class, () ->
                complaintService.submitFeedback(c.getId().toString(), req, citizenPrincipal, "127.0.0.1")
        );
    }

    @Test
    @DisplayName("Feedback: Rating out of bounds (< 1 or > 5) rejected with BadRequestException")
    void testInvalidRating_BadRequestRejected() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setStatus(ComplaintStatus.RESOLVED);
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));

        SubmitFeedbackRequest reqLow = new SubmitFeedbackRequest(0, "Too low", 1L);
        assertThrows(BadRequestException.class, () ->
                complaintService.submitFeedback(c.getId().toString(), reqLow, citizenPrincipal, "127.0.0.1")
        );

        SubmitFeedbackRequest reqHigh = new SubmitFeedbackRequest(6, "Too high", 1L);
        assertThrows(BadRequestException.class, () ->
                complaintService.submitFeedback(c.getId().toString(), reqHigh, citizenPrincipal, "127.0.0.1")
        );
    }

    // ==========================================
    // 3. REOPENING METADATA & REPEATED REOPENING TESTS
    // ==========================================

    @Test
    @DisplayName("Reopening: Rejection populates latest reopening metadata and increments count")
    void testRejectResolution_PopulatesReopenMetadata() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setStatus(ComplaintStatus.PENDING_CITIZEN_CONFIRMATION);
        c.setReopenCount(0);
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(userRepository.findById(citizen.getId())).thenReturn(Optional.of(citizen));
        when(complaintRepository.save(any(Complaint.class))).thenAnswer(inv -> inv.getArgument(0));

        RejectResolutionRequest req = new RejectResolutionRequest("Patching failed immediately after heavy rain.", 1L);

        ComplaintResponse response = complaintService.rejectResolution(c.getId().toString(), req, null, citizenPrincipal, "127.0.0.1");

        assertEquals(ComplaintStatus.REOPENED.name(), response.getStatus());
        assertEquals(1, response.getReopenCount());
        assertEquals("Patching failed immediately after heavy rain.", response.getLastReopenedReason());
        assertEquals("Arun Kumar", response.getLastReopenedByName());
        assertNotNull(response.getLastReopenedAt());
        assertNotNull(c.getEscalatedAt());
    }

    @Test
    @DisplayName("Reopening: Repeated reopenings preserve complete history without overwriting previous history entries")
    void testRepeatedReopenings_PreserveHistoryIntegrity() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setStatus(ComplaintStatus.RESOLVED);
        c.setConfirmedAt(OffsetDateTime.now().minusDays(2));
        c.setReopenCount(1);
        c.setLastReopenedReason("First dispute");
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(userRepository.findById(citizen.getId())).thenReturn(Optional.of(citizen));
        when(complaintRepository.save(any(Complaint.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateStatusRequest req = new UpdateStatusRequest();
        req.setStatus(ComplaintStatus.REOPENED);
        req.setNotes("Second dispute: Pothole sinkhole returned larger.");
        req.setVersion(1L);

        ComplaintResponse response = complaintService.transitionStatus(c.getId().toString(), req, citizenPrincipal, "127.0.0.1");

        assertEquals(ComplaintStatus.REOPENED.name(), response.getStatus());
        assertEquals(2, response.getReopenCount());
        assertEquals("Second dispute: Pothole sinkhole returned larger.", c.getLastReopenedReason());
        assertEquals(citizen, c.getLastReopenedBy());
        assertTrue(c.getStatusHistory().size() >= 1);
        assertEquals(ComplaintStatus.REOPENED.name(), c.getStatusHistory().get(c.getStatusHistory().size() - 1).getNewStatus());
    }

    // ==========================================
    // 4. UNIFIED CASE ACTIVITY TIMELINE TESTS
    // ==========================================

    @Test
    @DisplayName("Timeline: getComplaintHistory enriches history entries with semantic event types")
    void testUnifiedTimeline_EnrichedEventTypes() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));

        ComplaintStatusHistory h1 = new ComplaintStatusHistory();
        h1.setId(UUID.randomUUID());
        h1.setComplaint(c);
        h1.setPreviousStatus(null);
        h1.setNewStatus(ComplaintStatus.SUBMITTED.name());
        h1.setChangedByUser(citizen);
        h1.setChangedByName("Arun Kumar");
        h1.setNotes("Filed report");
        h1.setCreatedAt(OffsetDateTime.now().minusDays(3));

        ComplaintStatusHistory h2 = new ComplaintStatusHistory();
        h2.setId(UUID.randomUUID());
        h2.setComplaint(c);
        h2.setPreviousStatus(ComplaintStatus.SUBMITTED.name());
        h2.setNewStatus(ComplaintStatus.ASSIGNED.name());
        h2.setChangedByUser(officerWard8);
        h2.setChangedByName("Kavitha Officer");
        h2.setNotes("Assigned technician");
        h2.setCreatedAt(OffsetDateTime.now().minusDays(2));

        ComplaintStatusHistory h3 = new ComplaintStatusHistory();
        h3.setId(UUID.randomUUID());
        h3.setComplaint(c);
        h3.setPreviousStatus(ComplaintStatus.ASSIGNED.name());
        h3.setNewStatus(ComplaintStatus.ASSIGNED.name());
        h3.setChangedByUser(officerWard8);
        h3.setChangedByName("Kavitha Officer");
        h3.setNotes("Priority updated from MEDIUM to HIGH. Reason: Traffic hazard");
        h3.setCreatedAt(OffsetDateTime.now().minusDays(1));

        ComplaintStatusHistory h4 = new ComplaintStatusHistory();
        h4.setId(UUID.randomUUID());
        h4.setComplaint(c);
        h4.setPreviousStatus(ComplaintStatus.PENDING_CITIZEN_CONFIRMATION.name());
        h4.setNewStatus(ComplaintStatus.REOPENED.name());
        h4.setChangedByUser(citizen);
        h4.setChangedByName("Arun Kumar");
        h4.setNotes("Citizen reported issue is not fixed");
        h4.setCreatedAt(OffsetDateTime.now());

        when(historyRepository.findByComplaintIdOrderByCreatedAtAsc(c.getId())).thenReturn(List.of(h1, h2, h3, h4));

        List<ComplaintHistoryResponse> timeline = complaintService.getComplaintHistory(c.getId().toString(), citizenPrincipal);

        assertEquals(4, timeline.size());
        assertEquals("SUBMITTED", timeline.get(0).getEventType());
        assertEquals("ASSIGNED", timeline.get(1).getEventType());
        assertEquals("PRIORITY_CHANGE", timeline.get(2).getEventType());
        assertEquals("REOPENED", timeline.get(3).getEventType());
    }

    @Test
    @DisplayName("WP6 / PH3-LIFE-02: Optimistic Locking: Conflicting version update is rejected with ConflictException")
    void testOptimisticLocking_VersionConflict_ThrowsConflictException() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setVersion(2L); // Current version in database
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));

        // Incoming request presents stale version 1L
        UpdatePriorityRequest req = new UpdatePriorityRequest(ComplaintPriority.HIGH, "Emergency upgrade", 1L);

        assertThrows(ConflictException.class, () ->
                complaintService.updatePriority(c.getId().toString(), req, officerWard8Principal, "127.0.0.1")
        );
        verify(complaintRepository, never()).save(any());
    }

    @Test
    @DisplayName("WP6 / PH3-LIFE-01: Lifecycle: Invalid status transition from terminal CLOSED status throws BadRequestException")
    void testTerminalStatus_TransitionRejected() {
        Complaint c = createBaseComplaint("Ward 08, Anna Nagar", citizen);
        c.setStatus(ComplaintStatus.CLOSED);
        when(complaintRepository.findById(c.getId())).thenReturn(Optional.of(c));
        when(userRepository.findById(officerWard8Principal.getId())).thenReturn(Optional.of(officerWard8));

        UpdateStatusRequest req = new UpdateStatusRequest();
        req.setStatus(ComplaintStatus.IN_PROGRESS);
        req.setNotes("Attempting to restart closed complaint");

        assertThrows(BadRequestException.class, () ->
                complaintService.transitionStatus(c.getId().toString(), req, officerWard8Principal, "127.0.0.1")
        );
        verify(complaintRepository, never()).save(any());
    }
}
