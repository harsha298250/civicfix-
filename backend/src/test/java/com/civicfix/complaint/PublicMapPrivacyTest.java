package com.civicfix.complaint;

import com.civicfix.complaint.dto.PublicMapComplaintResponse;
import com.civicfix.user.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class PublicMapPrivacyTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private ComplaintRepository complaintRepository;
    private ComplaintService complaintService;

    @BeforeEach
    void setUp() {
        complaintRepository = Mockito.mock(ComplaintRepository.class);
        complaintService = new ComplaintService(
                complaintRepository,
                Mockito.mock(ComplaintStatusHistoryRepository.class),
                Mockito.mock(ResolutionEvidenceRepository.class),
                Mockito.mock(ComplaintPhotoRepository.class),
                Mockito.mock(com.civicfix.user.UserRepository.class),
                Mockito.mock(com.civicfix.audit.AuditService.class),
                Mockito.mock(com.civicfix.storage.StorageService.class),
                Mockito.mock(com.civicfix.ai.AiTriageService.class),
                Mockito.mock(org.springframework.context.ApplicationEventPublisher.class),
                Mockito.mock(com.civicfix.complaint.sla.SlaService.class),
                Mockito.mock(com.civicfix.complaint.sla.SlaEscalationService.class),
                Mockito.mock(com.civicfix.ai.vision.VisionTriageProperties.class)
        );
        complaintService.setPublicMapMinimumGroupSize(5);
    }

    private Complaint createTestComplaint(String ward, String category, Double lat, Double lng, String citizenEmail) {
        User citizen = new User();
        citizen.setId(UUID.randomUUID());
        citizen.setFullName("Private Citizen Name");
        citizen.setEmail(citizenEmail);
        citizen.setPhone("+919840123456");

        Complaint c = new Complaint();
        c.setId(UUID.randomUUID());
        c.setReferenceId("CF-2026-" + (10000 + new Random().nextInt(89999)));
        c.setCitizen(citizen);
        c.setTitle("Pothole near street corner");
        c.setDescription("Resident personal note with phone +91 98401 23456");
        c.setAddress("42 Resident Street, Anna Nagar");
        c.setCategory(category);
        c.setStatus(ComplaintStatus.SUBMITTED);
        c.setPriority(ComplaintPriority.MEDIUM);
        c.setWard(ward);
        c.setLatitude(lat != null ? BigDecimal.valueOf(lat) : null);
        c.setLongitude(lng != null ? BigDecimal.valueOf(lng) : null);
        c.setCreatedAt(OffsetDateTime.now());
        return c;
    }

    @Test
    @DisplayName("Stage 2.7: Multi-citizen cross-ward complaints (< 5 per ward) retain civic coordinates without suppression")
    void multiCitizenCrossWardComplaintsRetainCoordinates() {
        List<Complaint> mockList = List.of(
                createTestComplaint("Ward 10, Chennai", "ROADS", 13.0827, 80.2707, "citizena@example.com"),
                createTestComplaint("Ward 22, Madurai", "GARBAGE", 9.9252, 78.1198, "citizenb@example.com"),
                createTestComplaint("Ward 05, Coimbatore", "STREET_LIGHT", 11.0168, 76.9558, "citizenc@example.com")
        );
        when(complaintRepository.findAllForPublicMap(any(Pageable.class))).thenReturn(mockList);

        List<PublicMapComplaintResponse> responses = complaintService.getPublicMapComplaints(
                null, null, null, null, null, null, 250);

        assertEquals(3, responses.size());
        assertFalse(responses.get(0).getLocationSuppressed());
        assertFalse(responses.get(0).getLocationUnavailable());
        assertEquals(new BigDecimal("13.0827"), responses.get(0).getLatitude());
        assertEquals(new BigDecimal("80.2707"), responses.get(0).getLongitude());

        assertEquals(new BigDecimal("9.9252"), responses.get(1).getLatitude());
        assertEquals(new BigDecimal("78.1198"), responses.get(1).getLongitude());

        assertEquals(new BigDecimal("11.0168"), responses.get(2).getLatitude());
        assertEquals(new BigDecimal("76.9558"), responses.get(2).getLongitude());
    }

    @Test
    @DisplayName("Stage 2.7: Missing coordinates keep complaint in public list with locationUnavailable=true")
    void missingCoordinatesStayInPublicListMarkedUnavailable() {
        List<Complaint> mockList = List.of(
                createTestComplaint("Ward 08", "ROADS", 13.0850, 80.2100, "a@example.com"),
                createTestComplaint("Ward 09", "WATER_SEWERAGE", null, null, "b@example.com")
        );
        when(complaintRepository.findAllForPublicMap(any(Pageable.class))).thenReturn(mockList);

        List<PublicMapComplaintResponse> responses = complaintService.getPublicMapComplaints(
                null, null, null, null, null, null, 250);

        assertEquals(2, responses.size());
        assertFalse(responses.get(0).getLocationUnavailable());
        assertNotNull(responses.get(0).getLatitude());

        assertTrue(responses.get(1).getLocationUnavailable());
        assertFalse(responses.get(1).getLocationSuppressed());
        assertNull(responses.get(1).getLatitude());
        assertNull(responses.get(1).getLongitude());
    }

    @Test
    @DisplayName("Stage 2.7: Category filtering preserves civic coordinates without differencing suppression")
    void categoryFilteringPreservesCivicCoordinates() {
        List<Complaint> mockList = List.of(
                createTestComplaint("Ward 20", "ROADS", 13.0600, 80.2500, "a@example.com"),
                createTestComplaint("Ward 20", "GARBAGE", 13.0620, 80.2520, "b@example.com")
        );
        when(complaintRepository.findAllForPublicMap(any(Pageable.class))).thenReturn(mockList);

        List<PublicMapComplaintResponse> filteredRoads = complaintService.getPublicMapComplaints(
                null, null, null, null, null, "ROADS", 250);

        assertEquals(1, filteredRoads.size());
        assertFalse(filteredRoads.get(0).getLocationSuppressed());
        assertEquals(new BigDecimal("13.0600"), filteredRoads.get(0).getLatitude());
        assertEquals(new BigDecimal("80.2500"), filteredRoads.get(0).getLongitude());
    }

    @Test
    @DisplayName("Public map response strictly excludes sensitive personal and internal fields in JSON")
    void sensitiveFieldsNeverAppearInPublicResponseJson() throws Exception {
        Complaint complaint = createTestComplaint("Ward 05", "Electrical", 13.0827194, 80.2707321, "private@example.com");
        PublicMapComplaintResponse resp = PublicMapComplaintResponse.fromEntity(complaint, 1);

        String json = objectMapper.writeValueAsString(resp);
        JsonNode node = objectMapper.readTree(json);

        assertFalse(node.has("title"), "Public map response must NEVER contain complaint title");
        assertFalse(node.has("referenceId"), "Public map response must NEVER contain reference ID");
        assertFalse(node.has("description"), "Public map response must NEVER contain description");
        assertFalse(node.has("address"), "Public map response must NEVER contain address");
        assertFalse(node.has("citizen"), "Public map response must NEVER contain citizen PII");
        assertFalse(node.has("citizenId"), "Public map response must NEVER contain citizen ID");
        assertFalse(node.has("citizenPhone"), "Public map response must NEVER contain phone");
        assertFalse(node.has("citizenEmail"), "Public map response must NEVER contain email");
        assertFalse(node.has("internalNotes"), "Public map response must NEVER contain internal notes");
        assertFalse(node.has("assignedOfficer"), "Public map response must NEVER contain assigned officer");
        assertFalse(node.has("assignedWorker"), "Public map response must NEVER contain assigned worker");
        assertFalse(node.has("evidence"), "Public map response must NEVER contain evidence URLs");

        assertTrue(node.has("id"));
        assertTrue(node.has("category"));
        assertTrue(node.has("status"));
        assertTrue(node.has("priority"));
        assertTrue(node.has("ward"));
        assertTrue(node.has("latitude"));
        assertTrue(node.has("longitude"));
        assertTrue(node.has("locationSuppressed"));
        assertTrue(node.has("locationUnavailable"));
        assertTrue(node.has("aggregated"));
        assertTrue(node.has("count"));
    }
}
