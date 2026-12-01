package com.civicfix.analytics;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * WP-1: Standardized In-Memory and Statistical Metric Calculator.
 * Provides deterministic calculation functions for mean, median, min, max,
 * SLA adherence rates, rework rates, and submission vs. resolution cohort classifications.
 * 
 * Guarantees zero division-by-zero errors and strict rounding to 1 decimal place.
 */
public class AnalyticsMetricCalculator {

    /**
     * Calculates statistical distribution (mean, median, min, max) for a list of durations.
     * Handles odd and even sample sizes accurately according to standard median definitions.
     * 
     * @param durationHours List of duration values in hours.
     * @return DurationStatistics containing mean, median, min, max, or null if list is empty.
     */
    public static DurationStatistics calculateDurationStatistics(List<Double> durationHours) {
        if (durationHours == null || durationHours.isEmpty()) {
            return new DurationStatistics(null, null, null, null, 0);
        }

        List<Double> cleanValues = durationHours.stream()
                .filter(Objects::nonNull)
                .filter(d -> !d.isNaN() && !d.isInfinite() && d >= 0.0)
                .sorted()
                .toList();

        if (cleanValues.isEmpty()) {
            return new DurationStatistics(null, null, null, null, 0);
        }

        int size = cleanValues.size();
        double min = cleanValues.get(0);
        double max = cleanValues.get(size - 1);
        double sum = cleanValues.stream().mapToDouble(Double::doubleValue).sum();
        double mean = sum / size;

        double median;
        if (size % 2 == 1) {
            median = cleanValues.get(size / 2);
        } else {
            median = (cleanValues.get((size / 2) - 1) + cleanValues.get(size / 2)) / 2.0;
        }

        return new DurationStatistics(
                round1Decimal(mean),
                round1Decimal(median),
                round1Decimal(min),
                round1Decimal(max),
                size
        );
    }

    /**
     * Calculates SLA compliance percentage:
     * (Complaints resolved on or before SLA deadline / Total evaluated complaints) * 100.
     * 
     * @param metCount Number of complaints meeting SLA deadline.
     * @param totalWithSla Total complaints with an applicable SLA deadline.
     * @return Compliance rate rounded to 1 decimal place, or 100.0 if totalWithSla is 0.
     */
    public static Double calculateSlaComplianceRate(long metCount, long totalWithSla) {
        if (totalWithSla <= 0) {
            return 100.0;
        }
        double rate = ((double) metCount * 100.0) / totalWithSla;
        return round1Decimal(Math.min(100.0, Math.max(0.0, rate)));
    }

    /**
     * Calculates Rework rate percentage:
     * (Complaints with REWORK_REQUESTED / Total verified/evaluated complaints) * 100.
     * 
     * @param reworkCount Complaints with rework requested.
     * @param evaluatedCount Total evaluated complaints.
     * @return Rework rate percentage, or 0.0 if evaluatedCount is 0.
     */
    public static Double calculateReworkRate(long reworkCount, long evaluatedCount) {
        if (evaluatedCount <= 0) {
            return 0.0;
        }
        double rate = ((double) reworkCount * 100.0) / evaluatedCount;
        return round1Decimal(Math.min(100.0, Math.max(0.0, rate)));
    }

    /**
     * Calculates active backlog count excluding completed, closed, or rejected complaints.
     */
    public static boolean isOperationalBacklog(String status) {
        if (status == null) return false;
        String s = status.trim().toUpperCase();
        return s.equals("SUBMITTED") || s.equals("UNDER_REVIEW") ||
               s.equals("ASSIGNED") || s.equals("IN_PROGRESS") ||
               s.equals("REWORK_REQUESTED");
    }

    /**
     * Helper to round doubles to 1 decimal place safely.
     */
    public static Double round1Decimal(Double val) {
        if (val == null || val.isNaN() || val.isInfinite()) {
            return null;
        }
        return BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    public record DurationStatistics(
            Double meanHours,
            Double medianHours,
            Double minHours,
            Double maxHours,
            long sampleSize
    ) {}
}
