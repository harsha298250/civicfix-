package com.civicfix.analytics.dto;

import java.util.Map;

/**
 * WP-2: Department Performance & Comparative Workload Intelligence DTO.
 * Encapsulates department workload, SLA compliance, capacity, and resolution velocity.
 * Explicitly distinguishes departments with zero registered staff.
 */
public record DepartmentPerformanceItem(
        String department,
        long totalComplaints,
        long activeBacklog,
        long completedCount,
        long overdueCount,
        long unassignedCount,
        long activeStaffCount,
        Double workloadPerWorker,
        Double meanResolutionHours,
        Double medianResolutionHours,
        Double slaCompliancePercent,
        Double reworkRatePercent,
        Map<String, Long> priorityBreakdown,
        Map<String, Long> categoryBreakdown,
        long sampleSize,
        boolean hasStaffingData
) {
    // Backward compatibility constructor
    public DepartmentPerformanceItem(
            String department,
            long totalComplaints,
            long activeBacklog,
            long completedCount,
            long overdueCount,
            long unassignedCount,
            long activeStaffCount,
            Double workloadPerWorker,
            Double meanResolutionHours,
            Double medianResolutionHours,
            Double slaCompliancePercent,
            Double reworkRatePercent,
            Map<String, Long> priorityBreakdown,
            Map<String, Long> categoryBreakdown,
            long sampleSize
    ) {
        this(department, totalComplaints, activeBacklog, completedCount, overdueCount,
                unassignedCount, activeStaffCount, workloadPerWorker, meanResolutionHours,
                medianResolutionHours, slaCompliancePercent, reworkRatePercent,
                priorityBreakdown, categoryBreakdown, sampleSize, activeStaffCount > 0);
    }
}
