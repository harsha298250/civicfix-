package com.civicfix.analytics.dto;

import java.math.BigDecimal;
import java.util.Map;

/**
 * WP-3: GIS Spatial Analytics & Ward Boundary Intelligence DTO.
 * Exposes ward-level volume, density, resolution velocity, and SLA adherence.
 * Explicitly tracks coordinate sample size and whether centroid is complaint-derived.
 */
public record WardSpatialAnalyticsItem(
        String ward,
        String zone,
        long totalComplaints,
        long activeBacklog,
        long resolvedCount,
        long overdueCount,
        Double resolutionRatePercent,
        Double medianResolutionHours,
        Double slaCompliancePercent,
        BigDecimal centerLatitude,
        BigDecimal centerLongitude,
        Map<String, Long> categoryDistribution,
        Map<String, Long> priorityDistribution,
        boolean isOfficialBoundaryAvailable,
        long coordinateSampleSize,
        boolean hasUsableCoordinates
) {
    // Backward compatibility constructor
    public WardSpatialAnalyticsItem(
            String ward,
            String zone,
            long totalComplaints,
            long activeBacklog,
            long resolvedCount,
            long overdueCount,
            Double resolutionRatePercent,
            Double medianResolutionHours,
            Double slaCompliancePercent,
            BigDecimal centerLatitude,
            BigDecimal centerLongitude,
            Map<String, Long> categoryDistribution,
            Map<String, Long> priorityDistribution,
            boolean isOfficialBoundaryAvailable
    ) {
        this(ward, zone, totalComplaints, activeBacklog, resolvedCount, overdueCount,
                resolutionRatePercent, medianResolutionHours, slaCompliancePercent,
                centerLatitude, centerLongitude, categoryDistribution, priorityDistribution,
                isOfficialBoundaryAvailable,
                (centerLatitude != null && centerLongitude != null) ? totalComplaints : 0L,
                (centerLatitude != null && centerLongitude != null));
    }
}
