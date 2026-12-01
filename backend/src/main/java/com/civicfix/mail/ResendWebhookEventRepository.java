package com.civicfix.mail;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ResendWebhookEventRepository extends JpaRepository<ResendWebhookEvent, UUID> {
    Optional<ResendWebhookEvent> findBySvixId(String svixId);
    boolean existsBySvixId(String svixId);
}
