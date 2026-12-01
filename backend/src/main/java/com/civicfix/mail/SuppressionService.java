package com.civicfix.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * SuppressionService
 *
 * Enforces email suppression rules against bounces and complaints.
 * Normalizes email addresses consistently (lowercase local + domain)
 * to prevent circumventing suppression through case variants.
 */
@Service
public class SuppressionService {

    private static final Logger log = LoggerFactory.getLogger(SuppressionService.class);

    private final SuppressedRecipientRepository repository;

    @Autowired
    public SuppressionService(SuppressedRecipientRepository repository) {
        this.repository = repository;
    }

    /**
     * Canonical email normalization policy matching V31 lowercase unique constraints.
     */
    public static String normalizeEmail(String email) {
        if (email == null) {
            return null;
        }
        String trimmed = email.trim();
        int atIndex = trimmed.indexOf('@');
        if (atIndex <= 0 || atIndex == trimmed.length() - 1) {
            return trimmed.toLowerCase(Locale.ROOT);
        }
        String local = trimmed.substring(0, atIndex).toLowerCase(Locale.ROOT);
        String domain = trimmed.substring(atIndex + 1).toLowerCase(Locale.ROOT);
        return local + "@" + domain;
    }

    public boolean isSuppressed(String email) {
        if (email == null || email.isBlank()) {
            return false;
        }
        String normalized = normalizeEmail(email);
        return repository.existsByEmailNormalized(normalized);
    }

    @Transactional
    public void recordSuppression(String email, String reason, UUID sourceOutboxId, String providerMessageId) {
        if (email == null || email.isBlank()) {
            return;
        }
        String normalized = normalizeEmail(email);
        Optional<SuppressedRecipient> existing = repository.findByEmailNormalized(normalized);
        if (existing.isPresent()) {
            log.info("[SUPPRESSION] Email {} already suppressed ({})", maskEmail(normalized), existing.get().getReason());
            return;
        }
        SuppressedRecipient record = new SuppressedRecipient(normalized, reason, sourceOutboxId, providerMessageId);
        repository.save(record);
        log.warn("[SUPPRESSION] Added {} to suppression list due to {}", maskEmail(normalized), reason);
    }

    private static String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return "***";
        }
        int at = email.indexOf('@');
        String local = email.substring(0, at);
        String domain = email.substring(at);
        if (local.length() <= 2) {
            return local.charAt(0) + "***" + domain;
        }
        return local.charAt(0) + "***" + local.charAt(local.length() - 1) + domain;
    }
}
