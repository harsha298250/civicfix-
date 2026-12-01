package com.civicfix.storage;

import com.civicfix.common.exception.BadRequestException;
import com.civicfix.common.exception.ForbiddenException;
import com.civicfix.common.exception.ResourceNotFoundException;
import com.civicfix.complaint.Complaint;
import com.civicfix.complaint.ComplaintPhoto;
import com.civicfix.complaint.ComplaintPhotoRepository;
import com.civicfix.complaint.ComplaintRepository;
import com.civicfix.complaint.ComplaintService;
import com.civicfix.security.UserPrincipal;
import com.civicfix.user.Role;
import com.civicfix.user.RoleName;
import com.civicfix.user.User;
import com.civicfix.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Task 1: Complaint Photo Storage Reliability Test Suite (12 Core Acceptance Criteria)")
class ComplaintPhotoStorageReliabilityTest {

    private S3Client mockS3Client;
    private S3Presigner mockS3Presigner;
    private LocalStorageService mockLocalStorageService;
    private NeonS3StorageService neonStorageService;

    private static final String BUCKET_NAME = "civicfix-complaint-images";
    private static final String REGION = "us-east-2";
    private static final String ENDPOINT = "https://s3.us-east-2.amazonaws.com";

    @BeforeEach
    void setUp() {
        mockS3Client = mock(S3Client.class);
        mockS3Presigner = mock(S3Presigner.class);
        mockLocalStorageService = mock(LocalStorageService.class);

        neonStorageService = new NeonS3StorageService(
                BUCKET_NAME,
                REGION,
                ENDPOINT,
                "AKIA_MOCK_ACCESS_KEY",
                "MOCK_SECRET_ACCESS_KEY",
                mockLocalStorageService,
                mockS3Client,
                mockS3Presigner
        );
    }

    @Test
    @DisplayName("1. Successful photo upload: stores to S3 with collision-resistant key and metadata")
    void test1_SuccessfulPhotoUpload() throws Exception {
        byte[] jpegBytes = TestImageHelper.createValidJpeg(16, 16);
        MockMultipartFile file = new MockMultipartFile("file", "street_pothole.jpg", "image/jpeg", jpegBytes);
        UUID complaintId = UUID.randomUUID();
        String uploaderId = UUID.randomUUID().toString();

        when(mockS3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().build());

        StorageResult result = neonStorageService.storeImage(file, "complaints/" + complaintId, uploaderId);

        assertNotNull(result);
        assertEquals("NEON_S3", result.storageProvider());
        assertTrue(result.objectKey().startsWith("complaints/" + complaintId + "/"));
        assertTrue(result.objectKey().endsWith(".jpg"));
        assertEquals("image/jpeg", result.contentType());
        assertEquals(jpegBytes.length, result.fileSize());
        assertNotNull(result.sha256Checksum());
        assertEquals(64, result.sha256Checksum().length());

        ArgumentCaptor<PutObjectRequest> putCaptor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(mockS3Client).putObject(putCaptor.capture(), any(RequestBody.class));
        PutObjectRequest putReq = putCaptor.getValue();
        assertEquals(BUCKET_NAME, putReq.bucket());
        assertEquals(result.objectKey(), putReq.key());
        assertEquals("image/jpeg", putReq.contentType());
        assertEquals("street_pothole.jpg", putReq.metadata().get("original-filename"));
        assertEquals(uploaderId, putReq.metadata().get("uploader-id"));
    }

    @Test
    @DisplayName("2. Successful photo retrieval: streams binary resource and generates presigned URL")
    void test2_SuccessfulPhotoRetrieval() throws Exception {
        byte[] expectedBytes = TestImageHelper.createValidJpeg(10, 10);
        String filename = "photo-abc-123.jpg";
        String subDir = "complaints/test-id";
        String objectKey = subDir + "/" + filename;

        // Mock S3 GetObject stream
        ResponseInputStream<GetObjectResponse> s3Stream = new ResponseInputStream<>(
                GetObjectResponse.builder().contentLength((long) expectedBytes.length).build(),
                AbortableInputStream.create(new ByteArrayInputStream(expectedBytes))
        );
        when(mockS3Client.getObject(any(GetObjectRequest.class))).thenReturn(s3Stream);

        Resource resource = neonStorageService.loadFileAsResource(filename, subDir);
        assertNotNull(resource);
        assertArrayEquals(expectedBytes, resource.getInputStream().readAllBytes());

        // Mock presigned URL generation
        URL presignedUrl = new URL("https://s3.us-east-2.amazonaws.com/" + BUCKET_NAME + "/" + objectKey + "?X-Amz-Signature=sig123");
        PresignedGetObjectRequest mockPresignedReq = mock(PresignedGetObjectRequest.class);
        when(mockPresignedReq.url()).thenReturn(presignedUrl);
        when(mockS3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(mockPresignedReq);

        String generatedUrl = neonStorageService.generatePresignedDownloadUrl(objectKey, 15);
        assertNotNull(generatedUrl);
        assertEquals(presignedUrl.toString(), generatedUrl);
    }

    @Test
    @DisplayName("3. Image persistence across simulated application restart")
    void test3_ImagePersistenceAfterSimulatedRestart(@TempDir Path tempDir) throws Exception {
        // Use LocalStorageService on temp directory to prove persistence across service re-instantiation
        LocalStorageService instance1 = new LocalStorageService(tempDir.toString());
        byte[] pngBytes = TestImageHelper.createValidPng(8, 8);
        MockMultipartFile file = new MockMultipartFile("file", "water_leak.png", "image/png", pngBytes);

        StorageResult stored = instance1.storeImage(file, "complaints/restart-test", "user-123");
        assertNotNull(stored);
        String filename = stored.resourceUrl().substring(stored.resourceUrl().lastIndexOf('/') + 1);

        // Simulate application restart: instance1 is destroyed, instance2 is started on same path
        LocalStorageService instance2 = new LocalStorageService(tempDir.toString());
        Resource retrieved = instance2.loadFileAsResource(filename, "complaints/restart-test");

        assertNotNull(retrieved);
        assertTrue(retrieved.exists());
        try (InputStream is = retrieved.getInputStream()) {
            assertArrayEquals(pngBytes, is.readAllBytes());
        }
    }

    @Test
    @DisplayName("4. Missing object handling: throws ResourceNotFoundException on non-existent object")
    void test4_MissingObjectHandling() {
        when(mockS3Client.getObject(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().message("Object not found").build());

        assertThrows(ResourceNotFoundException.class, () ->
                neonStorageService.loadFileAsResource("nonexistent.jpg", "complaints/123")
        );
    }

    @Test
    @DisplayName("5. Invalid file rejection: empty file, disguised script, and MIME mismatch rejected")
    void test5_InvalidFileRejection() {
        UUID complaintId = UUID.randomUUID();

        // 5a. Empty file (0 bytes)
        MockMultipartFile emptyFile = new MockMultipartFile("file", "empty.jpg", "image/jpeg", new byte[0]);
        assertThrows(BadRequestException.class, () -> neonStorageService.storeImage(emptyFile, complaintId));

        // 5b. Malicious script disguised as JPG
        MockMultipartFile disguisedFile = new MockMultipartFile(
                "file", "script.jpg", "image/jpeg", "<script>alert('xss')</script>".getBytes(StandardCharsets.UTF_8));
        assertThrows(BadRequestException.class, () -> neonStorageService.storeImage(disguisedFile, complaintId));

        // 5c. MIME mismatch: Declared image/jpeg but binary content is PNG
        byte[] pngBytes = TestImageHelper.createValidPng(4, 4);
        MockMultipartFile mismatchFile = new MockMultipartFile("file", "mismatch.jpg", "image/jpeg", pngBytes);
        BadRequestException ex = assertThrows(BadRequestException.class, () -> neonStorageService.storeImage(mismatchFile, complaintId));
        assertTrue(ex.getMessage().contains("does not match binary PNG content"));
    }

    @Test
    @DisplayName("6. Oversized file rejection: rejects file exceeding 10MB limit")
    void test6_OversizedFileRejection() {
        byte[] oversizedBytes = new byte[10 * 1024 * 1024 + 1];
        // Set JPEG magic bytes at offset 0-2 so magic check passes and size check fails
        oversizedBytes[0] = (byte) 0xFF;
        oversizedBytes[1] = (byte) 0xD8;
        oversizedBytes[2] = (byte) 0xFF;

        MockMultipartFile oversized = new MockMultipartFile("file", "huge.jpg", "image/jpeg", oversizedBytes);
        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                neonStorageService.storeImage(oversized, UUID.randomUUID())
        );
        assertTrue(ex.getMessage().contains("exceeds the 10MB maximum upload limit"));
    }

    @Test
    @DisplayName("7. Unauthorized upload rejection: non-owner citizen cannot upload to another citizen's complaint")
    void test7_UnauthorizedUpload() {
        ComplaintRepository complaintRepo = mock(ComplaintRepository.class);
        ComplaintPhotoRepository photoRepo = mock(ComplaintPhotoRepository.class);
        UserRepository userRepo = mock(UserRepository.class);

        Complaint complaint = new Complaint();
        complaint.setId(UUID.randomUUID());
        User owner = new User();
        owner.setId(UUID.randomUUID());
        complaint.setCitizen(owner);

        when(complaintRepo.findById(eq(complaint.getId()))).thenReturn(Optional.of(complaint));

        // Attempt upload as an unrelated citizen
        UUID strangerId = UUID.randomUUID();
        User stranger = new User();
        stranger.setId(strangerId);
        stranger.setEmail("stranger@citizen.org");
        stranger.setAccountStatus("ACTIVE");
        stranger.setEmailVerified(true);
        stranger.setRoles(Set.of(new Role(RoleName.CITIZEN)));
        UserPrincipal strangerPrincipal = new UserPrincipal(stranger);

        com.civicfix.complaint.ComplaintStatusHistoryRepository historyRepo = mock(com.civicfix.complaint.ComplaintStatusHistoryRepository.class);
        com.civicfix.complaint.ResolutionEvidenceRepository evidenceRepo = mock(com.civicfix.complaint.ResolutionEvidenceRepository.class);
        com.civicfix.audit.AuditService auditService = mock(com.civicfix.audit.AuditService.class);

        // Instantiate service with 7-argument constructor
        ComplaintService complaintService = new ComplaintService(
                complaintRepo, historyRepo, evidenceRepo, photoRepo, userRepo, auditService, neonStorageService
        );

        MockMultipartFile file = new MockMultipartFile("files", "test.jpg", "image/jpeg", TestImageHelper.createValidJpeg(4, 4));

        assertThrows(ForbiddenException.class, () ->
                complaintService.addComplaintPhotos(complaint.getId().toString(), List.of(file), strangerPrincipal, "127.0.0.1")
        );
    }

    @Test
    @DisplayName("8. Unauthorized image retrieval: non-owner citizen cannot retrieve another citizen's private photo")
    void test8_UnauthorizedImageRetrieval() {
        ComplaintRepository complaintRepo = mock(ComplaintRepository.class);
        ComplaintPhotoRepository photoRepo = mock(ComplaintPhotoRepository.class);

        UUID complaintId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID strangerId = UUID.randomUUID();

        Complaint complaint = new Complaint();
        complaint.setId(complaintId);
        User owner = new User();
        owner.setId(ownerId);
        complaint.setCitizen(owner);

        ComplaintPhoto photo = new ComplaintPhoto(complaint, "/api/complaints/photos/files/private_photo.jpg");
        photo.setObjectKey("complaints/" + complaintId + "/private_photo.jpg");

        when(photoRepo.findFirstByPhotoUrlEndingWith(eq("private_photo.jpg"))).thenReturn(Optional.of(photo));

        User stranger = new User();
        stranger.setId(strangerId);
        stranger.setEmail("stranger@citizen.org");
        stranger.setAccountStatus("ACTIVE");
        stranger.setEmailVerified(true);
        stranger.setRoles(Set.of(new Role(RoleName.CITIZEN)));
        UserPrincipal strangerPrincipal = new UserPrincipal(stranger);

        com.civicfix.complaint.ComplaintStatusHistoryRepository historyRepo = mock(com.civicfix.complaint.ComplaintStatusHistoryRepository.class);
        com.civicfix.complaint.ResolutionEvidenceRepository evidenceRepo = mock(com.civicfix.complaint.ResolutionEvidenceRepository.class);
        com.civicfix.audit.AuditService auditService = mock(com.civicfix.audit.AuditService.class);

        ComplaintService complaintService = new ComplaintService(
                complaintRepo, historyRepo, evidenceRepo, photoRepo, null, auditService, neonStorageService
        );

        assertThrows(ForbiddenException.class, () ->
                complaintService.loadEvidenceFile("private_photo.jpg", strangerPrincipal)
        );
    }

    @Test
    @DisplayName("9. Object storage service failure: propagates IOException and aborts operation")
    void test9_ObjectStorageServiceFailure() {
        when(mockS3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(S3Exception.builder().message("Internal S3 Storage Failure").build());

        MockMultipartFile file = new MockMultipartFile("file", "valid.jpg", "image/jpeg", TestImageHelper.createValidJpeg(4, 4));

        IOException ex = assertThrows(IOException.class, () ->
                neonStorageService.storeImage(file, UUID.randomUUID())
        );
        assertTrue(ex.getMessage().contains("Failed to persist image to cloud storage"));
    }

    @Test
    @DisplayName("10. Database persistence failure after upload triggers cleanup of uploaded file")
    void test10_DatabasePersistenceFailureTriggersCleanup() {
        ComplaintRepository complaintRepo = mock(ComplaintRepository.class);
        ComplaintPhotoRepository photoRepo = mock(ComplaintPhotoRepository.class);
        UserRepository userRepo = mock(UserRepository.class);

        UUID complaintId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        User owner = new User();
        owner.setId(ownerId);
        owner.setEmail("owner@citizen.org");
        owner.setAccountStatus("ACTIVE");
        owner.setEmailVerified(true);
        owner.setRoles(Set.of(new Role(RoleName.CITIZEN)));

        Complaint complaint = new Complaint();
        complaint.setId(complaintId);
        complaint.setCitizen(owner);

        when(complaintRepo.findById(eq(complaintId))).thenReturn(Optional.of(complaint));
        when(userRepo.findById(eq(ownerId))).thenReturn(Optional.of(owner));

        // DB save fails with RuntimeException
        when(photoRepo.save(any(ComplaintPhoto.class))).thenThrow(new RuntimeException("PostgreSQL Connection Terminated"));

        UserPrincipal ownerPrincipal = new UserPrincipal(owner);

        StorageService mockStorage = mock(StorageService.class);
        try {
            when(mockStorage.storeImage(any(), any(), any())).thenReturn(
                    new StorageResult("complaints/" + complaintId + "/uploaded.jpg", "NEON_S3", "/api/complaints/photos/files/uploaded.jpg", "uploaded.jpg", 100, "image/jpeg", "sha256")
            );
        } catch (IOException ignored) {}

        com.civicfix.complaint.ComplaintStatusHistoryRepository historyRepo = mock(com.civicfix.complaint.ComplaintStatusHistoryRepository.class);
        com.civicfix.complaint.ResolutionEvidenceRepository evidenceRepo = mock(com.civicfix.complaint.ResolutionEvidenceRepository.class);
        com.civicfix.audit.AuditService auditService = mock(com.civicfix.audit.AuditService.class);

        ComplaintService complaintService = new ComplaintService(
                complaintRepo, historyRepo, evidenceRepo, photoRepo, userRepo, auditService, mockStorage
        );

        MockMultipartFile file = new MockMultipartFile("files", "test.jpg", "image/jpeg", TestImageHelper.createValidJpeg(4, 4));

        assertThrows(RuntimeException.class, () ->
                complaintService.addComplaintPhotos(complaintId.toString(), List.of(file), ownerPrincipal, "127.0.0.1")
        );

        // Verifies cleanup of uploaded file was invoked
        verify(mockStorage).deleteFile(eq("uploaded.jpg"), eq("complaints/" + complaintId));
    }

    @Test
    @DisplayName("11. Cleanup or recovery of orphaned objects via deleteObject")
    void test11_CleanupOrphanedObjects() {
        String objectKey = "complaints/orphaned-id/stale-photo.jpg";
        neonStorageService.deleteObject(objectKey);

        ArgumentCaptor<DeleteObjectRequest> captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(mockS3Client).deleteObject(captor.capture());
        assertEquals(BUCKET_NAME, captor.getValue().bucket());
        assertEquals(objectKey, captor.getValue().key());
    }

    @Test
    @DisplayName("12. Multiple photos associated with one complaint, bounded at maximum 5")
    void test12_MultiplePhotosBoundedAtFive() {
        ComplaintRepository complaintRepo = mock(ComplaintRepository.class);
        ComplaintPhotoRepository photoRepo = mock(ComplaintPhotoRepository.class);
        UserRepository userRepo = mock(UserRepository.class);

        UUID complaintId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        User owner = new User();
        owner.setId(ownerId);
        owner.setEmail("owner@citizen.org");
        owner.setAccountStatus("ACTIVE");
        owner.setEmailVerified(true);
        owner.setRoles(Set.of(new Role(RoleName.CITIZEN)));

        Complaint complaint = new Complaint();
        complaint.setId(complaintId);
        complaint.setCitizen(owner);

        // Pre-populate with 4 photos
        for (int i = 0; i < 4; i++) {
            complaint.getPhotos().add(new ComplaintPhoto(complaint, "/api/complaints/photos/files/p" + i + ".jpg"));
        }

        when(complaintRepo.findById(eq(complaintId))).thenReturn(Optional.of(complaint));
        UserPrincipal ownerPrincipal = new UserPrincipal(owner);

        com.civicfix.complaint.ComplaintStatusHistoryRepository historyRepo = mock(com.civicfix.complaint.ComplaintStatusHistoryRepository.class);
        com.civicfix.complaint.ResolutionEvidenceRepository evidenceRepo = mock(com.civicfix.complaint.ResolutionEvidenceRepository.class);
        com.civicfix.audit.AuditService auditService = mock(com.civicfix.audit.AuditService.class);

        ComplaintService complaintService = new ComplaintService(
                complaintRepo, historyRepo, evidenceRepo, photoRepo, userRepo, auditService, neonStorageService
        );

        // Attempting to add 2 photos when 4 already exist (4 + 2 = 6 > 5 limit)
        MockMultipartFile file1 = new MockMultipartFile("files", "img1.jpg", "image/jpeg", TestImageHelper.createValidJpeg(2, 2));
        MockMultipartFile file2 = new MockMultipartFile("files", "img2.jpg", "image/jpeg", TestImageHelper.createValidJpeg(2, 2));

        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                complaintService.addComplaintPhotos(complaintId.toString(), List.of(file1, file2), ownerPrincipal, "127.0.0.1")
        );
        assertTrue(ex.getMessage().contains("maximum of 5 incident photographs is permitted"));
    }
}
