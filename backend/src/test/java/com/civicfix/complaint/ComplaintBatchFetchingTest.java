package com.civicfix.complaint;

import com.civicfix.complaint.dto.ComplaintResponse;
import org.hibernate.annotations.BatchSize;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("WP4 / PH8-PERF-01: Hibernate Batch Size Configuration & DTO Mapping Tests")
public class ComplaintBatchFetchingTest {

    @Test
    @DisplayName("N+1 Optimization: Complaint.photos has @BatchSize(size = 25) annotation configured")
    void testPhotosBatchSizeAnnotation() throws NoSuchFieldException {
        Field photosField = Complaint.class.getDeclaredField("photos");
        BatchSize batchSize = photosField.getAnnotation(BatchSize.class);

        assertNotNull(batchSize, "photos field must be annotated with @BatchSize to prevent N+1 queries");
        assertEquals(25, batchSize.size(), "Batch size must be configured to 25 items");
    }

    @Test
    @DisplayName("N+1 Optimization: Complaint.evidenceList has @BatchSize(size = 25) annotation configured")
    void testEvidenceListBatchSizeAnnotation() throws NoSuchFieldException {
        Field evidenceField = Complaint.class.getDeclaredField("evidenceList");
        BatchSize batchSize = evidenceField.getAnnotation(BatchSize.class);

        assertNotNull(batchSize, "evidenceList field must be annotated with @BatchSize to prevent N+1 queries");
        assertEquals(25, batchSize.size(), "Batch size must be configured to 25 items");
    }

    @Test
    @DisplayName("N+1 Optimization: Complaint.statusHistory has @BatchSize(size = 25) annotation configured")
    void testStatusHistoryBatchSizeAnnotation() throws NoSuchFieldException {
        Field historyField = Complaint.class.getDeclaredField("statusHistory");
        BatchSize batchSize = historyField.getAnnotation(BatchSize.class);

        assertNotNull(batchSize, "statusHistory field must be annotated with @BatchSize to prevent N+1 queries");
        assertEquals(25, batchSize.size(), "Batch size must be configured to 25 items");
    }

    @Test
    @DisplayName("DTO Integrity: ComplaintResponse fromEntity properly maps batched collections without data loss")
    void testComplaintResponseMapping() {
        Complaint complaint = new Complaint();
        complaint.setId(UUID.randomUUID());
        complaint.setTitle("Pothole near Anna Salai");
        complaint.setStatus(ComplaintStatus.IN_PROGRESS);

        ComplaintPhoto photo = new ComplaintPhoto();
        photo.setId(UUID.randomUUID());
        photo.setPhotoUrl("https://storage.civicfix.org/photo-1.jpg");
        photo.setComplaint(complaint);
        complaint.getPhotos().add(photo);

        ResolutionEvidence evidence = new ResolutionEvidence();
        evidence.setId(UUID.randomUUID());
        evidence.setEvidenceNotes("Road repaired and leveled");
        evidence.setPhotoUrl("https://storage.civicfix.org/evidence-1.jpg");
        evidence.setComplaint(complaint);
        complaint.getEvidenceList().add(evidence);

        ComplaintResponse response = ComplaintResponse.fromEntity(complaint);

        assertNotNull(response);
        assertEquals(complaint.getId(), response.getId());
        assertEquals("Pothole near Anna Salai", response.getTitle());
        assertEquals(1, response.getPhotos().size());
        assertEquals("https://storage.civicfix.org/photo-1.jpg", response.getPhotos().get(0));
        assertEquals(1, response.getEvidence().size());
        assertEquals("Road repaired and leveled", response.getEvidence().get(0).getEvidenceNotes());
    }
}
