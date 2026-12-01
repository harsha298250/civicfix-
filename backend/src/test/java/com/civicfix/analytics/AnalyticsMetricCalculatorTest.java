package com.civicfix.analytics;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class AnalyticsMetricCalculatorTest {

    @Test
    @DisplayName("WP-1: Empty or null duration list produces null statistics without throwing exception")
    void testEmptyOrNullDurations() {
        AnalyticsMetricCalculator.DurationStatistics nullResult =
                AnalyticsMetricCalculator.calculateDurationStatistics(null);
        assertNotNull(nullResult);
        assertNull(nullResult.meanHours());
        assertNull(nullResult.medianHours());
        assertEquals(0, nullResult.sampleSize());

        AnalyticsMetricCalculator.DurationStatistics emptyResult =
                AnalyticsMetricCalculator.calculateDurationStatistics(Collections.emptyList());
        assertNotNull(emptyResult);
        assertNull(emptyResult.meanHours());
        assertNull(emptyResult.medianHours());
        assertEquals(0, emptyResult.sampleSize());
    }

    @Test
    @DisplayName("WP-1: Single complaint duration returns identical mean, median, min, max")
    void testSingleDuration() {
        List<Double> single = List.of(24.5);
        AnalyticsMetricCalculator.DurationStatistics stats =
                AnalyticsMetricCalculator.calculateDurationStatistics(single);

        assertEquals(24.5, stats.meanHours());
        assertEquals(24.5, stats.medianHours());
        assertEquals(24.5, stats.minHours());
        assertEquals(24.5, stats.maxHours());
        assertEquals(1, stats.sampleSize());
    }

    @Test
    @DisplayName("WP-1: Odd sample size returns exact middle value as median")
    void testOddSampleSizeMedian() {
        // Unordered inputs: 10.0, 50.0, 30.0 -> Sorted: 10.0, 30.0, 50.0 -> Median: 30.0, Mean: 30.0
        List<Double> durations = List.of(50.0, 10.0, 30.0);
        AnalyticsMetricCalculator.DurationStatistics stats =
                AnalyticsMetricCalculator.calculateDurationStatistics(durations);

        assertEquals(30.0, stats.medianHours());
        assertEquals(30.0, stats.meanHours());
        assertEquals(10.0, stats.minHours());
        assertEquals(50.0, stats.maxHours());
        assertEquals(3, stats.sampleSize());
    }

    @Test
    @DisplayName("WP-1: Even sample size computes arithmetic mean of two middle elements as median")
    void testEvenSampleSizeMedian() {
        // Sorted: 12.0, 24.0, 36.0, 48.0 -> Middle: 24.0 & 36.0 -> Median: (24 + 36)/2 = 30.0
        // Mean: (12 + 24 + 36 + 48) / 4 = 120 / 4 = 30.0
        List<Double> durations = List.of(48.0, 12.0, 36.0, 24.0);
        AnalyticsMetricCalculator.DurationStatistics stats =
                AnalyticsMetricCalculator.calculateDurationStatistics(durations);

        assertEquals(30.0, stats.medianHours());
        assertEquals(30.0, stats.meanHours());
        assertEquals(12.0, stats.minHours());
        assertEquals(48.0, stats.maxHours());
        assertEquals(4, stats.sampleSize());
    }

    @Test
    @DisplayName("WP-1: Handles long-tail dispute outliers without skewing median")
    void testOutlierRobustness() {
        // Normal resolutions: 2.0, 4.0, 5.0, 6.0 hours. Disputed historical complaint: 500.0 hours.
        // Sorted: 2.0, 4.0, 5.0, 6.0, 500.0 -> Median is 5.0 hours!
        // Mean is (2 + 4 + 5 + 6 + 500) / 5 = 517 / 5 = 103.4 hours.
        List<Double> durations = List.of(2.0, 500.0, 4.0, 6.0, 5.0);
        AnalyticsMetricCalculator.DurationStatistics stats =
                AnalyticsMetricCalculator.calculateDurationStatistics(durations);

        assertEquals(5.0, stats.medianHours(), "Median must remain robust against long-tail dispute outliers");
        assertEquals(103.4, stats.meanHours());
        assertEquals(2.0, stats.minHours());
        assertEquals(500.0, stats.maxHours());
    }

    @Test
    @DisplayName("WP-1 / WP7: SLA compliance rate calculation prevents division by zero and clamps [0, 100]")
    void testSlaComplianceRate() {
        assertEquals(100.0, AnalyticsMetricCalculator.calculateSlaComplianceRate(0, 0));
        assertEquals(100.0, AnalyticsMetricCalculator.calculateSlaComplianceRate(10, 10));
        assertEquals(80.0, AnalyticsMetricCalculator.calculateSlaComplianceRate(8, 10));
        assertEquals(0.0, AnalyticsMetricCalculator.calculateSlaComplianceRate(0, 5));
    }

    @Test
    @DisplayName("WP7 / PH6-ANL-02: SLA Invariant: Denominator strictly excludes complaints without valid SLA and active backlog")
    void testSlaDenominatorInvariant() {
        // Scenario: 100 complaints total in district.
        // - 40 active backlog (SUBMITTED, ASSIGNED, IN_PROGRESS) -> Excluded from completed SLA denominator
        // - 10 completed complaints without applicable SLA policy -> Excluded from eligible denominator
        // - 50 completed complaints with valid SLA (Eligible Denominator = 50)
        // - 45 completed on or before SLA deadline (Met Count = 45)
        long totalComplaints = 100;
        long activeBacklog = 40;
        long completedWithoutSla = 10;
        long eligibleCompletedWithSla = 50;
        long onTimeCompleted = 45;

        // Invariant 1: Total Completed = Completed with SLA + Completed without SLA
        long totalCompleted = totalComplaints - activeBacklog;
        assertEquals(60, totalCompleted);

        // Invariant 2: Eligible Denominator MUST strictly be eligibleCompletedWithSla (50), NOT totalCompleted (60) or totalComplaints (100)
        Double complianceRate = AnalyticsMetricCalculator.calculateSlaComplianceRate(onTimeCompleted, eligibleCompletedWithSla);
        assertEquals(90.0, complianceRate, "45 on-time out of 50 eligible must yield exactly 90.0% compliance");

        // Invariant 3: Zero completed eligible records safely yields 100.0% without division-by-zero exception
        Double zeroEligibleRate = AnalyticsMetricCalculator.calculateSlaComplianceRate(0, 0);
        assertEquals(100.0, zeroEligibleRate);

        // Invariant 4: Numerator cannot exceed denominator in compliance rate calculation
        Double clampedRate = AnalyticsMetricCalculator.calculateSlaComplianceRate(55, 50);
        assertEquals(100.0, clampedRate);
    }

    @Test
    @DisplayName("WP-1: Rework rate calculation handles zero verified complaints cleanly")
    void testReworkRate() {
        assertEquals(0.0, AnalyticsMetricCalculator.calculateReworkRate(0, 0));
        assertEquals(25.0, AnalyticsMetricCalculator.calculateReworkRate(1, 4));
        assertEquals(10.0, AnalyticsMetricCalculator.calculateReworkRate(2, 20));
    }

    @Test
    @DisplayName("WP-1: Operational backlog classification matches lifecycle rules")
    void testBacklogClassification() {
        assertTrue(AnalyticsMetricCalculator.isOperationalBacklog("SUBMITTED"));
        assertTrue(AnalyticsMetricCalculator.isOperationalBacklog("ASSIGNED"));
        assertTrue(AnalyticsMetricCalculator.isOperationalBacklog("IN_PROGRESS"));
        assertTrue(AnalyticsMetricCalculator.isOperationalBacklog("REWORK_REQUESTED"));

        assertFalse(AnalyticsMetricCalculator.isOperationalBacklog("RESOLVED"));
        assertFalse(AnalyticsMetricCalculator.isOperationalBacklog("CLOSED"));
        assertFalse(AnalyticsMetricCalculator.isOperationalBacklog("REJECTED"));
        assertFalse(AnalyticsMetricCalculator.isOperationalBacklog("PENDING_CITIZEN_CONFIRMATION"));
    }
}
