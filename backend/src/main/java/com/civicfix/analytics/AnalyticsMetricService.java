package com.civicfix.analytics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * WP-1: Unified Municipal Analytics Metric Service.
 * Serves as the authoritative municipal calculation engine.
 * Eliminates metric drift and ensures consistent handling of:
 * - Soft-deleted records (c.deleted_at IS NULL)
 * - Duplicate complaints (distinguished from master complaints)
 * - Mean and median resolution time (using SQL PERCENTILE_CONT or in-memory fallback)
 * - Distinct submission vs. resolution cohort aggregations
 * - SLA compliance denominator precision
 */
@Service
@Transactional(readOnly = true)
public class AnalyticsMetricService {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsMetricService.class);

    private final JdbcTemplate jdbcTemplate;

    @Autowired
    public AnalyticsMetricService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Computes the authoritative MunicipalMetricSummary for a given temporal window,
     * optional ward filter, and optional department filter.
     * 
     * @param from Start timestamp (inclusive, UTC).
     * @param to End timestamp (inclusive, UTC).
     * @param ward Optional target ward (null or 'ALL' for municipal-wide).
     * @param category Optional target category.
     * @param cohortBasis "SUBMISSION_COHORT" (filtered on c.created_at) or "RESOLUTION_PERIOD" (filtered on resolution time).
     * @return Standardized MunicipalMetricSummary DTO.
     */
    public MunicipalMetricSummary computeMunicipalSummary(
            OffsetDateTime from,
            OffsetDateTime to,
            String ward,
            String category,
            String cohortBasis
    ) {
        String effectiveCohort = (cohortBasis != null && cohortBasis.equalsIgnoreCase("RESOLUTION_PERIOD"))
                ? "RESOLUTION_PERIOD" : "SUBMISSION_COHORT";

        StringBuilder where = new StringBuilder(" WHERE c.deleted_at IS NULL ");
        List<Object> paramsList = new ArrayList<>();

        if ("SUBMISSION_COHORT".equals(effectiveCohort)) {
            if (from != null) {
                where.append(" AND c.created_at >= ? ");
                paramsList.add(Timestamp.from(from.toInstant()));
            }
            if (to != null) {
                where.append(" AND c.created_at <= ? ");
                paramsList.add(Timestamp.from(to.toInstant()));
            }
        } else {
            // RESOLUTION_PERIOD: filtered by resolution timestamp
            if (from != null) {
                where.append(" AND COALESCE(c.confirmed_at, c.updated_at) >= ? AND c.status IN ('RESOLVED', 'CLOSED') ");
                paramsList.add(Timestamp.from(from.toInstant()));
            }
            if (to != null) {
                where.append(" AND COALESCE(c.confirmed_at, c.updated_at) <= ? AND c.status IN ('RESOLVED', 'CLOSED') ");
                paramsList.add(Timestamp.from(to.toInstant()));
            }
        }

        if (ward != null && !ward.isBlank() && !ward.equalsIgnoreCase("ALL")) {
            where.append(" AND LOWER(c.ward) = LOWER(?) ");
            paramsList.add(ward.trim());
        }
        if (category != null && !category.isBlank() && !category.equalsIgnoreCase("ALL")) {
            where.append(" AND LOWER(c.category) = LOWER(?) ");
            paramsList.add(category.trim());
        }

        Object[] params = paramsList.toArray();
        String whereClause = where.toString();

        // 1. Status Counts & Volume Aggregates
        String sqlStatus = "SELECT c.status, COUNT(*) AS cnt FROM complaints c " + whereClause + " GROUP BY c.status";
        Map<String, Long> countsByStatus = new LinkedHashMap<>();
        jdbcTemplate.query(sqlStatus, rs -> {
            countsByStatus.put(rs.getString("status"), rs.getLong("cnt"));
        }, params);

        long totalComplaints = countsByStatus.values().stream().mapToLong(Long::longValue).sum();

        long resolvedCount = countsByStatus.getOrDefault("RESOLVED", 0L);
        long closedCount = countsByStatus.getOrDefault("CLOSED", 0L);
        long activeBacklog = countsByStatus.entrySet().stream()
                .filter(e -> AnalyticsMetricCalculator.isOperationalBacklog(e.getKey()))
                .mapToLong(Map.Entry::getValue)
                .sum();

        // 2. Ward Counts
        String sqlWard = "SELECT COALESCE(NULLIF(TRIM(c.ward), ''), 'Unassigned') AS ward_name, COUNT(*) AS cnt FROM complaints c "
                + whereClause + " GROUP BY c.ward ORDER BY cnt DESC";
        Map<String, Long> countsByWard = new LinkedHashMap<>();
        jdbcTemplate.query(sqlWard, rs -> {
            countsByWard.put(rs.getString("ward_name"), rs.getLong("cnt"));
        }, params);

        // 3. Category Counts
        String sqlCategory = "SELECT c.category, COUNT(*) AS cnt FROM complaints c "
                + whereClause + " GROUP BY c.category ORDER BY cnt DESC";
        Map<String, Long> countsByCategory = new LinkedHashMap<>();
        jdbcTemplate.query(sqlCategory, rs -> {
            countsByCategory.put(rs.getString("category"), rs.getLong("cnt"));
        }, params);

        // 4. Overdue Complaints (Active complaints exceeding SLA deadline)
        String sqlOverdue = "SELECT COUNT(*) FROM complaints c " + whereClause
                + " AND c.sla_due_at < NOW() AND c.status NOT IN ('RESOLVED', 'CLOSED', 'REJECTED')";
        Long overdueCountObj = jdbcTemplate.queryForObject(sqlOverdue, Long.class, params);
        long overdueCount = overdueCountObj != null ? overdueCountObj : 0L;

        // 5. Unassigned Complaints
        String sqlUnassigned = "SELECT COUNT(*) FROM complaints c " + whereClause
                + " AND c.assigned_officer_id IS NULL AND c.assigned_worker_id IS NULL AND c.status NOT IN ('RESOLVED', 'CLOSED', 'REJECTED')";
        Long unassignedObj = jdbcTemplate.queryForObject(sqlUnassigned, Long.class, params);
        long unassignedCount = unassignedObj != null ? unassignedObj : 0L;

        // 6. Duplicates Linked Count
        String sqlDuplicates = "SELECT COUNT(*) FROM complaints c " + whereClause + " AND c.duplicate_of_id IS NOT NULL";
        Long dupObj = jdbcTemplate.queryForObject(sqlDuplicates, Long.class, params);
        long dupCount = dupObj != null ? dupObj : 0L;

        // 7. Resolution Duration Statistics (Mean, Median, Min, Max in hours)
        String sqlDurations = """
            SELECT 
                EXTRACT(EPOCH FROM (COALESCE(c.confirmed_at, c.updated_at) - c.created_at)) / 3600.0 AS duration_hours
            FROM complaints c
            """ + whereClause + """
              AND c.status IN ('RESOLVED', 'CLOSED')
              AND c.created_at IS NOT NULL
        """;
        List<Double> durations = jdbcTemplate.query(sqlDurations, (rs, rowNum) -> rs.getDouble("duration_hours"), params);
        AnalyticsMetricCalculator.DurationStatistics durationStats = AnalyticsMetricCalculator.calculateDurationStatistics(durations);

        // 8. Completed SLA Compliance Breakdown:
        // Authoritative definition: Completed cases resolved on or before SLA / Eligible completed cases with valid SLA * 100.
        // Cases without an SLA deadline are cleanly tracked as completedWithoutSla / activeWithoutSla and never distort compliance.
        String sqlSla = """
            SELECT 
                COUNT(CASE WHEN c.status IN ('RESOLVED', 'CLOSED') AND c.sla_due_at IS NOT NULL AND COALESCE(c.confirmed_at, c.updated_at) <= c.sla_due_at THEN 1 END) AS completed_on_time,
                COUNT(CASE WHEN c.status IN ('RESOLVED', 'CLOSED') AND c.sla_due_at IS NOT NULL AND COALESCE(c.confirmed_at, c.updated_at) > c.sla_due_at THEN 1 END) AS completed_late,
                COUNT(CASE WHEN c.status IN ('RESOLVED', 'CLOSED') AND c.sla_due_at IS NULL THEN 1 END) AS completed_without_sla,
                COUNT(CASE WHEN c.status IN ('RESOLVED', 'CLOSED') AND c.sla_due_at IS NOT NULL THEN 1 END) AS completed_eligible_sla,
                COUNT(CASE WHEN c.status NOT IN ('RESOLVED', 'CLOSED', 'REJECTED') AND c.sla_due_at IS NOT NULL AND c.sla_due_at >= NOW() THEN 1 END) AS active_on_track,
                COUNT(CASE WHEN c.status NOT IN ('RESOLVED', 'CLOSED', 'REJECTED') AND c.sla_due_at IS NOT NULL AND c.sla_due_at < NOW() THEN 1 END) AS active_overdue,
                COUNT(CASE WHEN c.status NOT IN ('RESOLVED', 'CLOSED', 'REJECTED') AND c.sla_due_at IS NULL THEN 1 END) AS active_without_sla
            FROM complaints c
            """ + whereClause;

        long[] slaCounts = jdbcTemplate.query(sqlSla, rs -> {
            if (rs.next()) {
                return new long[]{
                        rs.getLong("completed_on_time"),
                        rs.getLong("completed_late"),
                        rs.getLong("completed_without_sla"),
                        rs.getLong("completed_eligible_sla"),
                        rs.getLong("active_on_track"),
                        rs.getLong("active_overdue"),
                        rs.getLong("active_without_sla")
                };
            }
            return new long[]{0, 0, 0, 0, 0, 0, 0};
        }, params);

        long completedOnTime = slaCounts[0];
        long completedLate = slaCounts[1];
        long completedWithoutSla = slaCounts[2];
        long completedEligibleSla = slaCounts[3];
        long activeOnTrack = slaCounts[4];
        long activeOverdue = slaCounts[5];
        long activeWithoutSla = slaCounts[6];

        Double slaCompliancePercent = AnalyticsMetricCalculator.calculateSlaComplianceRate(completedOnTime, completedEligibleSla);

        // 9. Rework Rate Percentage (reopened cases / resolved cases * 100)
        String sqlRework = """
            WITH filtered_complaints AS (
                SELECT c.id, c.reopen_count FROM complaints c """ + whereClause + """
            ),
            events AS (
                SELECT csh.new_status, csh.complaint_id
                FROM complaint_status_history csh
                JOIN filtered_complaints fc ON fc.id = csh.complaint_id
            )
            SELECT 
                COUNT(DISTINCT CASE WHEN he.new_status = 'REWORK_REQUESTED' OR fc.reopen_count > 0 THEN fc.id END) AS rework_cnt,
                COUNT(DISTINCT fc.id) AS total_complaint_pool
            FROM filtered_complaints fc
            LEFT JOIN events he ON he.complaint_id = fc.id
        """;
        Double reworkRatePercent = jdbcTemplate.query(sqlRework, rs -> {
            if (rs.next()) {
                long reworkCnt = rs.getLong("rework_cnt");
                long totalPool = (resolvedCount + closedCount) > 0 ? (resolvedCount + closedCount) : rs.getLong("total_complaint_pool");
                return AnalyticsMetricCalculator.calculateReworkRate(reworkCnt, totalPool);
            }
            return 0.0;
        }, params);

        // 10. Overall Resolution Rate Percentage
        Double resolutionRatePercent = totalComplaints > 0
                ? AnalyticsMetricCalculator.round1Decimal(((double) (resolvedCount + closedCount) * 100.0) / totalComplaints)
                : 0.0;

        return new MunicipalMetricSummary(
                totalComplaints,
                activeBacklog,
                resolvedCount,
                closedCount,
                overdueCount,
                dupCount,
                unassignedCount,
                durationStats.meanHours(),
                durationStats.medianHours(),
                durationStats.minHours(),
                durationStats.maxHours(),
                resolutionRatePercent,
                slaCompliancePercent,
                reworkRatePercent,
                countsByStatus,
                countsByCategory,
                countsByWard,
                effectiveCohort,
                completedOnTime,
                completedLate,
                completedWithoutSla,
                activeOnTrack,
                activeOverdue,
                activeWithoutSla
        );
    }
}
