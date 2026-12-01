package com.civicfix.mail;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface SuppressedRecipientRepository extends JpaRepository<SuppressedRecipient, UUID> {
    Optional<SuppressedRecipient> findByEmailNormalized(String emailNormalized);
    boolean existsByEmailNormalized(String emailNormalized);
}
