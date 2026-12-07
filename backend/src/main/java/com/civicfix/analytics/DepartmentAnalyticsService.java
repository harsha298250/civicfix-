package com.civicfix.analytics;

import com.civicfix.analytics.dto.DepartmentPerformanceItem;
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
 * WP-2: Department Performance & Comparative Workload Intelligence Service.
 * Produces balanced department analytics considering active capacity, complaint priority,
 * and category complexity without creating unfair raw rankings.
 */
@Service
@Transactional(readOnly = true)
public class DepartmentAnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(DepartmentAnalyticsService.class);

    private final JdbcTemplate jdbcTemplate;

    @Autowired
    public DepartmentAnalyticsService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Computes comparative department performance across all or a specified department.
     * 
     * @param targetDepartment Optional filter for a specific department (e.g. 'Roads', 'Sanitation', or null for all).
     * @param from Start of observation window (inclusive).
     * @param to End of observation window (inclusive).
     * @return List of DepartmentPerformanceItem.
     */
    public List<DepartmentPerformanceItem> getDepartmentPerformance(
            String targetDepartment,
            OffsetDateTime from,
            OffsetDateTime to
    ) {
        // 1. Identify distinct active municipal departments from users table
        String sqlDepts = """
            SELECT DISTINCT COALESCE(u.department, 'Unassigned') AS dept_name
            FROM users u
            WHERE u.account_status = 'ACTIVE'
        """;
        List<String> departments = jdbcTemplate.query(sqlDepts, (rs, rowNum) -> rs.getString("dept_name"));

        if (targetDepartment != null && !targetDepartment.isBlank() && !targetDepartment.equalsIgnoreCase("ALL")) {
            departments = departments.stream()
                    .filter(d -> d.equalsIgnoreCase(targetDepartment.trim()))
                    .toList();
        }

        List<DepartmentPerformanceItem> result = new ArrayList<>();

        for (String dept : departments) {
            result.add(computeSingleDepartment(dept, from, to));
        }

        // Sort departments by active workload descending, then completed count descending
        result.sort(Comparator.comparing(DepartmentPerformanceItem::activeBacklog).reversed()
                .thenComparing(Comparator.comparing(DepartmentPerformanceItem::completedCount).reversed()));

        return result;
    }

    private DepartmentPerformanceItem computeSingleDepartment(String dept, OffsetDateTime from, OffsetDateTime to) {
        StringBuilder where = new StringBuilder(" WHERE c.deleted_at IS NULL ");
        List<Object> paramsList = new ArrayList<>();

        if ("Unassigned".equalsIgnoreCase(dept)) {
            where.append(" AND (u.department IS NULL OR u.department = '') ");
        } else {
            where.append(" AND LOWER(u.department) = LOWER(?) ");
            paramsList.add(dept);
        }

        if (from != null) {
            where.append(" AND c.created_at >= ? ");
            paramsList.add(Timestamp.from(from.toInstant()));
        }
        if (to != null) {
            where.append(" AND c.created_at <= ? ");
            paramsList.add(Timestamp.from(to.toInstant()));
        }

        Object[] params = paramsList.toArray();
        String whereClause = where.toString();

        // 1. Count active field workers & officers in this department using parameterized queries
        String sqlStaff;
        Object[] staffParams;
        if ("Unassigned".equalsIgnoreCase(dept)) {
            sqlStaff = "SELECT COUNT(DISTINCT u.id) FROM users u WHERE u.account_status = 'ACTIVE' AND (u.department IS NULL OR u.department = '')";
            staffParams = new Object[]{};
        } else {
            sqlStaff = "SELECT COUNT(DISTINCT u.id) FROM users u WHERE u.account_status = 'ACTIVE' AND LOWER(u.department) = LOWER(?)";
            staffParams = new Object[]{dept};
        }
        Long staffCountObj = jdbcTemplate.queryForObject(sqlStaff, Long.class, staffParams);
        long activeStaff = staffCountObj != null ? staffCountObj : 0L;
        boolean hasStaffing = activeStaff > 0;

        // 2. Complaint Volume, Backlog, and Completed Counts
        String sqlCounts = """
            SELECT 
                COUNT(DISTINCT c.id) AS total_cnt,
                COUNT(DISTINCT CASE WHEN c.status IN ('SUBMITTED', 'UNDER_REVIEW', 'ASSIGNED', 'IN_PROGRESS', 'REWORK_REQUESTED') THEN c.id END) AS backlog_cnt,
                COUNT(DISTINCT CASE WHEN c.status IN ('RESOLVED', 'CLOSED') THEN c.id END) AS completed_cnt,
                COUNT(DISTINCT CASE WHEN c.sla_due_at < NOW() AND c.status NOT IN ('RESOLVED', 'CLOSED', 'REJECTED') THEN c.id END) AS overdue_cnt,
                COUNT(DISTINCT CASE WHEN c.assigned_worker_id IS NULL AND c.assigned_officer_id IS NULL AND c.status NOT IN ('RESOLVED', 'CLOSED', 'REJECTED') THEN c.id END) AS unassigned_cnt
            FROM complaints c
            LEFT JOIN users u ON (c.assigned_worker_id = u.id OR c.assigned_officer_id = u.id)
            """ + whereClause;

        long[] counts = jdbcTemplate.query(sqlCounts, rs -> {
            if (rs.next()) {
                return new long[]{
                        rs.getLong("total_cnt"),
                        rs.getLong("backlog_cnt"),
                        rs.getLong("completed_cnt"),
                        rs.getLong("overdue_cnt"),
                        rs.getLong("unassigned_cnt")
                };
            }
            return new long[]{0, 0, 0, 0, 0};
        }, params);

        long total = counts[0];
        long backlog = counts[1];
        long completed = counts[2];
        long overdue = counts[3];
        long unassigned = counts[4];

        // 3. Workload per active worker
        Double workloadPerWorker = (activeStaff > 0)
                ? AnalyticsMetricCalculator.round1Decimal((double) backlog / activeStaff)
                : (double) backlog;

        // 4. Resolution Durations (Mean, Median)
        String sqlDurations = """
            SELECT 
                EXTRACT(EPOCH FROM (COALESCE(c.confirmed_at, c.updated_at) - c.created_at)) / 3600.0 AS dur_hours
            FROM complaints c
            LEFT JOIN users u ON (c.assigned_worker_id = u.id OR c.assigned_officer_id = u.id)
            """ + whereClause + " AND c.status IN ('RESOLVED', 'CLOSED') AND c.created_at IS NOT NULL";
        List<Double> durations = jdbcTemplate.query(sqlDurations, (rs, rowNum) -> rs.getDouble("dur_hours"), params);
        var durationStats = AnalyticsMetricCalculator.calculateDurationStatistics(durations);

        // 5. SLA Compliance
        String sqlSla = """
            SELECT 
                COUNT(CASE WHEN c.status IN ('RESOLVED', 'CLOSED') AND (c.sla_due_at IS NULL OR COALESCE(c.confirmed_at, c.updated_at) <= c.sla_due_at) THEN 1 END) AS met_cnt,
                COUNT(CASE WHEN c.sla_due_at IS NOT NULL THEN 1 END) AS total_with_sla
            FROM complaints c
            LEFT JOIN users u ON (c.assigned_worker_id = u.id OR c.assigned_officer_id = u.id)
            """ + whereClause;
        Double slaCompliance = jdbcTemplate.query(sqlSla, rs -> {
            if (rs.next()) {
                return AnalyticsMetricCalculator.calculateSlaComplianceRate(rs.getLong("met_cnt"), rs.getLong("total_with_sla"));
            }
            return 100.0;
        }, params);

        // 6. Rework Rate
        String sqlRework = """
            WITH dept_complaints AS (
                SELECT c.id FROM complaints c
                LEFT JOIN users u ON (c.assigned_worker_id = u.id OR c.assigned_officer_id = u.id)
                """ + whereClause + """
            ),
            events AS (
                SELECT csh.new_status, csh.complaint_id
                FROM complaint_status_history csh
                JOIN dept_complaints dc ON dc.id = csh.complaint_id
            )
            SELECT 
                COUNT(DISTINCT CASE WHEN he.new_status = 'REWORK_REQUESTED' THEN he.complaint_id END) AS rework_cnt,
                COUNT(DISTINCT CASE WHEN he.new_status IN ('RESOLVED', 'REWORK_REQUESTED', 'PENDING_CITIZEN_CONFIRMATION') THEN he.complaint_id END) AS verified_cnt
            FROM events he
        """;
        Double reworkRate = jdbcTemplate.query(sqlRework, rs -> {
            if (rs.next()) {
                return AnalyticsMetricCalculator.calculateReworkRate(rs.getLong("rework_cnt"), rs.getLong("verified_cnt"));
            }
            return 0.0;
        }, params);

        // 7. Priority and Category Breakdown
        String sqlPriority = """
            SELECT c.priority, COUNT(DISTINCT c.id) AS cnt
            FROM complaints c
            LEFT JOIN users u ON (c.assigned_worker_id = u.id OR c.assigned_officer_id = u.id)
            """ + whereClause + " GROUP BY c.priority";
        Map<String, Long> priorityMap = new LinkedHashMap<>();
        jdbcTemplate.query(sqlPriority, rs -> {
            priorityMap.put(rs.getString("priority"), rs.getLong("cnt"));
        }, params);

        String sqlCat = """
            SELECT c.category, COUNT(DISTINCT c.id) AS cnt
            FROM complaints c
            LEFT JOIN users u ON (c.assigned_worker_id = u.id OR c.assigned_officer_id = u.id)
            """ + whereClause + " GROUP BY c.category";
        Map<String, Long> catMap = new LinkedHashMap<>();
        jdbcTemplate.query(sqlCat, rs -> {
            catMap.put(rs.getString("category"), rs.getLong("cnt"));
        }, params);

        return new DepartmentPerformanceItem(
                dept,
                total,
                backlog,
                completed,
                overdue,
                unassigned,
                activeStaff,
                workloadPerWorker,
                durationStats.meanHours(),
                durationStats.medianHours(),
                slaCompliance,
                reworkRate,
                priorityMap,
                catMap,
                total,
                hasStaffing
        );
    }
}
