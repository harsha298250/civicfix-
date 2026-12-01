package com.civicfix.analytics.dto;

import java.time.OffsetDateTime;

/**
 * WP-4: Civic Anomaly & Early Warning Alert DTO.
 * Encapsulates deterministic anomaly detection signals with explainable evidence.
 */
public record CivicAnomalyItem(
        String alertId,
        String alertCategory,       // e.g. "VOLUME_SURGE", "RECURRING_INFRASTRUCTURE_FAILURE", "SLA_DETERIORATION"
        String ward,
        String complaintCategory,
        OffsetDateTime detectionTime,
        String baselinePeriod,
        String observationPeriod,
        long currentComplaintCount,
        long baselineComplaintCount,
        Double percentageDeviation,
        String severity,            // "LOW", "MEDIUM", "HIGH", "CRITICAL"
        Double confidenceScore,
        String explanation,
        String recommendedFollowUp,
        String alertStatus          // "DETECTED", "ACKNOWLEDGED", "INVESTIGATING", "RESOLVED", "DISMISSED"
) {}
