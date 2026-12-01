package com.civicfix.analytics;

import java.util.Map;

/**
 * WP-1: Standardized Municipal Decision Intelligence Summary DTO.
 * Unifies metrics across administrative and officer portals.
 * Strictly adheres to authoritative SLA definitions:
 * Completed SLA Compliance = Completed on-time with valid SLA / Eligible completed with valid SLA * 100.
 */
public record MunicipalMetricSummary(
        long totalComplaints,
        long activeBacklog,
        long resolvedCount,
        long closedCount,
        long overdueCount,
        long duplicateLinkedCount,
        long unassignedCount,
        Double meanResolutionHours,
        Double medianResolutionHours,
        Double minResolutionHours,
        Double maxResolutionHours,
        Double resolutionRatePercent,
        Double slaCompliancePercent,
        Double reworkRatePercent,
        Map<String, Long> countsByStatus,
        Map<String, Long> countsByCategory,
        Map<String, Long> countsByWard,
        String cohortBasis, // "SUBMISSION_COHORT" or "RESOLUTION_PERIOD"
        long completedOnTime,
        long completedLate,
        long completedWithoutSla,
        long activeOnTrack,
        long activeOverdue,
        long activeWithoutSla
) {
    // Backward compatibility constructor
    public MunicipalMetricSummary(
            long totalComplaints,
            long activeBacklog,
            long resolvedCount,
            long closedCount,
            long overdueCount,
            long duplicateLinkedCount,
            long unassignedCount,
            Double meanResolutionHours,
            Double medianResolutionHours,
            Double minResolutionHours,
            Double maxResolutionHours,
            Double resolutionRatePercent,
            Double slaCompliancePercent,
            Double reworkRatePercent,
            Map<String, Long> countsByStatus,
            Map<String, Long> countsByCategory,
            Map<String, Long> countsByWard,
            String cohortBasis
    ) {
        this(totalComplaints, activeBacklog, resolvedCount, closedCount, overdueCount,
                duplicateLinkedCount, unassignedCount, meanResolutionHours, medianResolutionHours,
                minResolutionHours, maxResolutionHours, resolutionRatePercent, slaCompliancePercent,
                reworkRatePercent, countsByStatus, countsByCategory, countsByWard, cohortBasis,
                0L, 0L, 0L, Math.max(0L, activeBacklog - overdueCount), overdueCount, 0L);
    }
}
