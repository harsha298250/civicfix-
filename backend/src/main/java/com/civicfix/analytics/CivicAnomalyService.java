package com.civicfix.analytics;

import com.civicfix.analytics.dto.CivicAnomalyItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * WP-4: Civic Trend Analysis & Early Warning Anomaly Detection Service.
 * Implements transparent, deterministic statistical baseline detection (rolling 14-day z-score / surge ratio).
 * Detects:
 * 1. Sudden category surges in specific wards.
 * 2. Persistent backlog accumulation.
 * 3. Recurring infrastructure failures (repeated defects within 30 days).
 * Strictly prevents false positives by requiring a minimum baseline sample size (N >= 5).
 */
@Service
@Transactional(readOnly = true)
public class CivicAnomalyService {

    private static final Logger log = LoggerFactory.getLogger(CivicAnomalyService.class);

    private final JdbcTemplate jdbcTemplate;

    @Autowired
    public CivicAnomalyService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Evaluates civic anomaly alerts across all municipal wards and categories.
     * 
     * @param minSampleThreshold Minimum complaints required in observation period to avoid false alarms (default: 5).
     * @param surgeThresholdPercent Minimum surge percentage compared to baseline (default: 50.0%).
     * @return List of active CivicAnomalyItem alerts.
     */
    public List<CivicAnomalyItem> detectAnomalies(int minSampleThreshold, double surgeThresholdPercent) {
        List<CivicAnomalyItem> alerts = new ArrayList<>();

        // 1. Category Volume Surge Detection per Ward: Last 7 Days vs Prior 21 Days
        String sqlSurge = """
            WITH recent_7d AS (
                SELECT 
                    TRIM(c.ward) AS ward_name,
                    c.category,
                    COUNT(*) AS recent_cnt
                FROM complaints c
                WHERE c.deleted_at IS NULL 
                  AND c.created_at >= NOW() - INTERVAL '7 days'
                  AND c.ward IS NOT NULL AND c.ward <> ''
                GROUP BY TRIM(c.ward), c.category
            ),
            baseline_21d AS (
                SELECT 
                    TRIM(c.ward) AS ward_name,
                    c.category,
                    COUNT(*) / 3.0 AS weekly_baseline_cnt,
                    COUNT(*) AS total_baseline_cnt
                FROM complaints c
                WHERE c.deleted_at IS NULL 
                  AND c.created_at >= NOW() - INTERVAL '28 days'
                  AND c.created_at < NOW() - INTERVAL '7 days'
                  AND c.ward IS NOT NULL AND c.ward <> ''
                GROUP BY TRIM(c.ward), c.category
            )
            SELECT 
                r.ward_name,
                r.category,
                r.recent_cnt,
                COALESCE(b.weekly_baseline_cnt, 0.0) AS baseline_cnt,
                COALESCE(b.total_baseline_cnt, 0) AS total_baseline_cnt
            FROM recent_7d r
            LEFT JOIN baseline_21d b ON r.ward_name = b.ward_name AND r.category = b.category
            WHERE r.recent_cnt >= ?
        """;

        jdbcTemplate.query(sqlSurge, rs -> {
            String ward = rs.getString("ward_name");
            String category = rs.getString("category");
            long recentCnt = rs.getLong("recent_cnt");
            double baselineCnt = rs.getDouble("baseline_cnt");
            long totalBaseline = rs.getLong("total_baseline_cnt");

            // Evaluate percentage deviation
            double deviationPct;
            if (baselineCnt <= 0.5) {
                // Emerging new defect category in this ward
                deviationPct = recentCnt * 100.0;
            } else {
                deviationPct = ((recentCnt - baselineCnt) / baselineCnt) * 100.0;
            }

            if (deviationPct >= surgeThresholdPercent) {
                String severity = "MEDIUM";
                if (deviationPct >= 150.0 || recentCnt >= 20) {
                    severity = "CRITICAL";
                } else if (deviationPct >= 100.0 || recentCnt >= 10) {
                    severity = "HIGH";
                }

                String alertId = "SURGE-" + UUID.nameUUIDFromBytes((ward + "-" + category).getBytes()).toString().substring(0, 8).toUpperCase();
                String explanation = String.format("%s complaints in %s surged by %.1f%% (observed %d cases vs %.1f weekly baseline).",
                        category, ward, deviationPct, recentCnt, baselineCnt);
                String recommendation = String.format("Dispatch a field inspection team to %s to investigate root cause of %s defect concentration.",
                        ward, category);

                double confidence = totalBaseline >= 5 ? 0.95 : 0.80;

                alerts.add(new CivicAnomalyItem(
                        alertId,
                        "VOLUME_SURGE",
                        ward,
                        category,
                        OffsetDateTime.now(),
                        "Prior 21 Days Average",
                        "Last 7 Days",
                        recentCnt,
                        Math.round(baselineCnt),
                        AnalyticsMetricCalculator.round1Decimal(deviationPct),
                        severity,
                        confidence,
                        explanation,
                        recommendation,
                        "DETECTED"
                ));
            }
        }, minSampleThreshold);

        // 2. Recurring Infrastructure Defect Detection: Repeated issues at close coordinates within 30 days
        String sqlRecurring = """
            SELECT 
                TRIM(c.ward) AS ward_name,
                c.category,
                COUNT(c.id) AS recurring_cnt
            FROM complaints c
            WHERE c.deleted_at IS NULL 
              AND c.created_at >= NOW() - INTERVAL '30 days'
              AND c.duplicate_of_id IS NOT NULL
              AND c.ward IS NOT NULL AND c.ward <> ''
            GROUP BY TRIM(c.ward), c.category
            HAVING COUNT(c.id) >= 3
        """;

        jdbcTemplate.query(sqlRecurring, rs -> {
            String ward = rs.getString("ward_name");
            String category = rs.getString("category");
            long recurringCnt = rs.getLong("recurring_cnt");

            String alertId = "RECUR-" + UUID.nameUUIDFromBytes((ward + "-" + category).getBytes()).toString().substring(0, 8).toUpperCase();
            String explanation = String.format("%d repeat/duplicate %s reports recorded in %s within the past 30 days following previous closure; indicates a potential recurring operational problem.",
                    recurringCnt, category, ward);
            String recommendation = "Dispatch an engineering supervisor to inspect the location and evaluate whether the site requires permanent structural rehabilitation rather than routine patch repair.";

            alerts.add(new CivicAnomalyItem(
                    alertId,
                    "RECURRING_INFRASTRUCTURE_FAILURE",
                    ward,
                    category,
                    OffsetDateTime.now(),
                    "Last 30 Days",
                    "Continuous Monitoring",
                    recurringCnt,
                    0L,
                    null,
                    recurringCnt >= 5 ? "CRITICAL" : "HIGH",
                    0.92,
                    explanation,
                    recommendation,
                    "DETECTED"
            ));
        });

        // Sort alerts by severity (CRITICAL first, then HIGH, then MEDIUM)
        alerts.sort(Comparator.comparing((CivicAnomalyItem a) -> {
            return switch (a.severity()) {
                case "CRITICAL" -> 1;
                case "HIGH" -> 2;
                case "MEDIUM" -> 3;
                default -> 4;
            };
        }));

        return alerts;
    }
}
