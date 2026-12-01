package com.civicfix.mail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SuppressionServiceTest {

    private SuppressedRecipientRepository repository;
    private SuppressionService suppressionService;

    @BeforeEach
    void setUp() {
        repository = mock(SuppressedRecipientRepository.class);
        suppressionService = new SuppressionService(repository);
    }

    @Test
    @DisplayName("normalizeEmail converts both local and domain parts to lowercase and trims surrounding whitespace")
    void testNormalizeEmailCanonicalPolicy() {
        assertEquals("citizen@example.com", SuppressionService.normalizeEmail("  Citizen@Example.COM  "));
        assertEquals("john.doe+tag@civicfix.org", SuppressionService.normalizeEmail("John.Doe+Tag@CivicFix.ORG"));
        assertNull(SuppressionService.normalizeEmail(null));
        assertEquals("invalid-no-at", SuppressionService.normalizeEmail("  INVALID-NO-AT  "));
    }

    @Test
    @DisplayName("isSuppressed queries repository using normalized lowercase address")
    void testIsSuppressedNormalizesAddress() {
        when(repository.existsByEmailNormalized("user@example.com")).thenReturn(true);

        assertTrue(suppressionService.isSuppressed("  User@Example.COM "));
        assertFalse(suppressionService.isSuppressed(null));
        assertFalse(suppressionService.isSuppressed("   "));

        verify(repository).existsByEmailNormalized("user@example.com");
    }

    @Test
    @DisplayName("recordSuppression saves new record when email is not already suppressed")
    void testRecordSuppressionNew() {
        when(repository.findByEmailNormalized("bounced@example.com")).thenReturn(Optional.empty());

        UUID outboxId = UUID.randomUUID();
        suppressionService.recordSuppression("  Bounced@Example.com  ", "BOUNCE", outboxId, "resend_123");

        verify(repository).save(any(SuppressedRecipient.class));
    }

    @Test
    @DisplayName("recordSuppression skips duplicate insertion when email is already recorded")
    void testRecordSuppressionDuplicateSkipped() {
        SuppressedRecipient existing = new SuppressedRecipient("bounced@example.com", "BOUNCE", null, null);
        when(repository.findByEmailNormalized("bounced@example.com")).thenReturn(Optional.of(existing));

        suppressionService.recordSuppression("bounced@example.com", "BOUNCE", null, null);

        verify(repository, never()).save(any(SuppressedRecipient.class));
    }
}
