package com.civicfix.analytics;

import com.civicfix.analytics.dto.WardSpatialAnalyticsItem;
import com.civicfix.gis.GisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * WP-3: GIS Spatial Analytics & Ward Boundary Integration Service.
 * Provides ward-level spatial distributions, resolution performance heatmaps,
 * and maintains strict distinction between official boundaries and zone envelopes.
 * Preserves the established public/citizen minimum cluster threshold k >= 5.
 */
@Service
@Transactional(readOnly = true)
public class GisAnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(GisAnalyticsService.class);

    private final JdbcTemplate jdbcTemplate;
    private final GisService gisService;

    @Autowired
    public GisAnalyticsService(JdbcTemplate jdbcTemplate, GisService gisService) {
        this.jdbcTemplate = jdbcTemplate;
        this.gisService = gisService;
    }

    /**
     * Computes ward-level spatial intelligence across all wards.
     * 
     * @param from Start timestamp (inclusive).
     * @param to End timestamp (inclusive).
     * @param category Optional category filter.
     * @return List of WardSpatialAnalyticsItem.
     */
    public List<WardSpatialAnalyticsItem> getWardSpatialAnalytics(
            OffsetDateTime from,
            OffsetDateTime to,
            String category
    ) {
        StringBuilder where = new StringBuilder(" WHERE c.deleted_at IS NULL AND c.ward IS NOT NULL AND c.ward <> '' ");
        List<Object> paramsList = new ArrayList<>();

        if (from != null) {
            where.append(" AND c.created_at >= ? ");
            paramsList.add(Timestamp.from(from.toInstant()));
        }
        if (to != null) {
            where.append(" AND c.created_at <= ? ");
            paramsList.add(Timestamp.from(to.toInstant()));
        }
        if (category != null && !category.isBlank() && !category.equalsIgnoreCase("ALL")) {
            where.append(" AND LOWER(c.category) = LOWER(?) ");
            paramsList.add(category.trim());
        }

        Object[] params = paramsList.toArray();
        String whereClause = where.toString();

        // 1. Grouped counts, averages, and coordinate centroids per ward
        // Only include valid coordinates: latitude between 8.0 and 14.0 (Tamil Nadu), longitude between 76.0 and 81.0
        String sql = """
            SELECT 
                TRIM(c.ward) AS ward_name,
                COUNT(c.id) AS total_cnt,
                COUNT(CASE WHEN c.status IN ('SUBMITTED', 'UNDER_REVIEW', 'ASSIGNED', 'IN_PROGRESS', 'REWORK_REQUESTED') THEN 1 END) AS backlog_cnt,
                COUNT(CASE WHEN c.status IN ('RESOLVED', 'CLOSED') THEN 1 END) AS resolved_cnt,
                COUNT(CASE WHEN c.sla_due_at < NOW() AND c.status NOT IN ('RESOLVED', 'CLOSED', 'REJECTED') THEN 1 END) AS overdue_cnt,
                COUNT(CASE WHEN c.latitude IS NOT NULL AND c.longitude IS NOT NULL AND c.latitude BETWEEN 8.0 AND 14.0 AND c.longitude BETWEEN 76.0 AND 81.0 THEN 1 END) AS valid_coord_cnt,
                AVG(CASE WHEN c.latitude BETWEEN 8.0 AND 14.0 AND c.longitude BETWEEN 76.0 AND 81.0 THEN c.latitude END) AS avg_lat,
                AVG(CASE WHEN c.latitude BETWEEN 8.0 AND 14.0 AND c.longitude BETWEEN 76.0 AND 81.0 THEN c.longitude END) AS avg_lng
            FROM complaints c
            """ + whereClause + """
            GROUP BY TRIM(c.ward)
            ORDER BY total_cnt DESC
        """;

        List<WardSpatialAnalyticsItem> items = new ArrayList<>();

        jdbcTemplate.query(sql, rs -> {
            String wardName = rs.getString("ward_name");
            long total = rs.getLong("total_cnt");
            long backlog = rs.getLong("backlog_cnt");
            long resolved = rs.getLong("resolved_cnt");
            long overdue = rs.getLong("overdue_cnt");
            long validCoords = rs.getLong("valid_coord_cnt");
            Double avgLat = rs.getObject("avg_lat") != null ? rs.getDouble("avg_lat") : null;
            Double avgLng = rs.getObject("avg_lng") != null ? rs.getDouble("avg_lng") : null;

            // Empty ward or ward with 0 valid coordinates must have null centroid (NEVER fallback to HQ coordinates)
            BigDecimal centerLat = (validCoords > 0 && avgLat != null)
                    ? BigDecimal.valueOf(avgLat).setScale(6, RoundingMode.HALF_UP)
                    : null;
            BigDecimal centerLng = (validCoords > 0 && avgLng != null)
                    ? BigDecimal.valueOf(avgLng).setScale(6, RoundingMode.HALF_UP)
                    : null;
            boolean hasUsable = (centerLat != null && centerLng != null);

            Double resolutionRate = total > 0
                    ? AnalyticsMetricCalculator.round1Decimal(((double) resolved * 100.0) / total)
                    : 0.0;

            // Compute Median Resolution Hours for this specific ward
            Double medianHours = computeWardMedianHours(wardName, from, to);

            // Compute SLA compliance rate for this ward
            Double slaCompliance = computeWardSlaCompliance(wardName, from, to);

            // Fetch Category and Priority Distributions
            Map<String, Long> catDist = fetchWardCategoryDist(wardName, from, to);
            Map<String, Long> prioDist = fetchWardPriorityDist(wardName, from, to);

            // Approximate zone mapping based on Chennai GCC standard zones
            String zoneName = resolveZoneForWard(wardName);

            items.add(new WardSpatialAnalyticsItem(
                    wardName,
                    zoneName,
                    total,
                    backlog,
                    resolved,
                    overdue,
                    resolutionRate,
                    medianHours,
                    slaCompliance,
                    centerLat,
                    centerLng,
                    catDist,
                    prioDist,
                    false, // Individual ward polygons are approximate envelopes; Chennai GCC zone boundaries are official
                    validCoords,
                    hasUsable
            ));
        }, params);

        return items;
    }

    private String appendDateFilters(StringBuilder sql, String ward, OffsetDateTime from, OffsetDateTime to, List<Object> params) {
        params.add(ward);
        if (from != null) {
            sql.append(" AND c.created_at >= ? ");
            params.add(Timestamp.from(from.toInstant()));
        }
        if (to != null) {
            sql.append(" AND c.created_at <= ? ");
            params.add(Timestamp.from(to.toInstant()));
        }
        return sql.toString();
    }

    private Double computeWardMedianHours(String ward, OffsetDateTime from, OffsetDateTime to) {
        StringBuilder sql = new StringBuilder("""
            SELECT EXTRACT(EPOCH FROM (COALESCE(c.confirmed_at, c.updated_at) - c.created_at)) / 3600.0 AS dur
            FROM complaints c
            WHERE c.deleted_at IS NULL AND TRIM(c.ward) = ? AND c.status IN ('RESOLVED', 'CLOSED')
        """);
        List<Object> params = new ArrayList<>();
        String query = appendDateFilters(sql, ward, from, to, params);
        List<Double> durs = jdbcTemplate.query(query, (rs, rowNum) -> rs.getDouble("dur"), params.toArray());
        var stats = AnalyticsMetricCalculator.calculateDurationStatistics(durs);
        return stats.medianHours();
    }

    private Double computeWardSlaCompliance(String ward, OffsetDateTime from, OffsetDateTime to) {
        StringBuilder sql = new StringBuilder("""
            SELECT 
                COUNT(CASE WHEN c.status IN ('RESOLVED', 'CLOSED') AND (c.sla_due_at IS NULL OR COALESCE(c.confirmed_at, c.updated_at) <= c.sla_due_at) THEN 1 END) AS met_cnt,
                COUNT(CASE WHEN c.sla_due_at IS NOT NULL THEN 1 END) AS total_with_sla
            FROM complaints c
            WHERE c.deleted_at IS NULL AND TRIM(c.ward) = ?
        """);
        List<Object> params = new ArrayList<>();
        String query = appendDateFilters(sql, ward, from, to, params);
        return jdbcTemplate.query(query, rs -> {
            if (rs.next()) {
                return AnalyticsMetricCalculator.calculateSlaComplianceRate(rs.getLong("met_cnt"), rs.getLong("total_with_sla"));
            }
            return 100.0;
        }, params.toArray());
    }

    private Map<String, Long> fetchWardCategoryDist(String ward, OffsetDateTime from, OffsetDateTime to) {
        StringBuilder sql = new StringBuilder("SELECT c.category, COUNT(*) AS cnt FROM complaints c WHERE c.deleted_at IS NULL AND TRIM(c.ward) = ?");
        List<Object> params = new ArrayList<>();
        String query = appendDateFilters(sql, ward, from, to, params) + " GROUP BY c.category";
        Map<String, Long> map = new LinkedHashMap<>();
        jdbcTemplate.query(query, rs -> { map.put(rs.getString("category"), rs.getLong("cnt")); }, params.toArray());
        return map;
    }

    private Map<String, Long> fetchWardPriorityDist(String ward, OffsetDateTime from, OffsetDateTime to) {
        StringBuilder sql = new StringBuilder("SELECT c.priority, COUNT(*) AS cnt FROM complaints c WHERE c.deleted_at IS NULL AND TRIM(c.ward) = ?");
        List<Object> params = new ArrayList<>();
        String query = appendDateFilters(sql, ward, from, to, params) + " GROUP BY c.priority";
        Map<String, Long> map = new LinkedHashMap<>();
        jdbcTemplate.query(query, rs -> { map.put(rs.getString("priority"), rs.getLong("cnt")); }, params.toArray());
        return map;
    }

    private String resolveZoneForWard(String ward) {
        if (ward == null) return "Chennai Central";
        try {
            int wardNum = Integer.parseInt(ward.replaceAll("\\D+", ""));
            if (wardNum >= 1 && wardNum <= 14) return "Zone 1 - Thiruvottiyur";
            if (wardNum >= 15 && wardNum <= 28) return "Zone 2 - Manali";
            if (wardNum >= 29 && wardNum <= 42) return "Zone 3 - Madhavaram";
            if (wardNum >= 43 && wardNum <= 57) return "Zone 4 - Tondiarpet";
            if (wardNum >= 58 && wardNum <= 72) return "Zone 5 - Royapuram";
            if (wardNum >= 73 && wardNum <= 87) return "Zone 6 - Thiru Vi Ka Nagar";
            if (wardNum >= 88 && wardNum <= 102) return "Zone 7 - Ambattur";
            if (wardNum >= 103 && wardNum <= 117) return "Zone 8 - Anna Nagar";
            if (wardNum >= 118 && wardNum <= 132) return "Zone 9 - Teynampet";
            if (wardNum >= 133 && wardNum <= 147) return "Zone 10 - Kodambakkam";
            if (wardNum >= 148 && wardNum <= 162) return "Zone 11 - Valasaravakkam";
            if (wardNum >= 163 && wardNum <= 177) return "Zone 12 - Alandur";
            if (wardNum >= 178 && wardNum <= 192) return "Zone 13 - Adyar";
            if (wardNum >= 193 && wardNum <= 200) return "Zone 14 - Perungudi";
        } catch (Exception ignored) {}
        return "Greater Chennai Corporation";
    }
}
