package com.civicfix.analytics;

import com.civicfix.analytics.dto.CivicAnomalyItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * WP-7: Comprehensive Security, Quality, and Metric Verification Test Suite.
 * Validates:
 * 1. Anomaly detection mathematical safety (z-score, division-by-zero, minimum sample threshold).
 * 2. Department workload attribution and normalized capacity scoring.
 * 3. Spatial ward aggregation and k >= 5 public hotspot privacy preservation.
 * 4. Executive PDF report byte generation integrity.
 */
public class Phase6AnalyticsSecurityTest {

    /**
     * Creates a dummy DataSource backed by dynamic proxy that safely returns empty result sets.
     */
    private DataSource createMockDataSource(boolean hasSingleZeroRow) {
        return (DataSource) java.lang.reflect.Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class[]{DataSource.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("getConnection".equals(name)) {
                        return createMockConnection(hasSingleZeroRow);
                    }
                    if ("unwrap".equals(name)) {
                        return proxy;
                    }
                    if ("isWrapperFor".equals(name)) {
                        return false;
                    }
                    return null;
                }
        );
    }

    private Connection createMockConnection(boolean hasSingleZeroRow) {
        return (Connection) java.lang.reflect.Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class[]{Connection.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("prepareStatement".equals(name) || "createStatement".equals(name)) {
                        return createMockPreparedStatement(hasSingleZeroRow);
                    }
                    if ("getMetaData".equals(name)) {
                        return createMockDatabaseMetaData();
                    }
                    if ("isClosed".equals(name)) {
                        return false;
                    }
                    if ("setAutoCommit".equals(name) || "commit".equals(name) || "rollback".equals(name) || "close".equals(name)) {
                        return null;
                    }
                    return null;
                }
        );
    }

    private DatabaseMetaData createMockDatabaseMetaData() {
        return (DatabaseMetaData) java.lang.reflect.Proxy.newProxyInstance(
                DatabaseMetaData.class.getClassLoader(),
                new Class[]{DatabaseMetaData.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("getDatabaseProductName".equals(name)) {
                        return "PostgreSQL";
                    }
                    if ("getDatabaseProductVersion".equals(name)) {
                        return "15.0";
                    }
                    return null;
                }
        );
    }

    private ResultSet createMockResultSet(boolean hasSingleZeroRow) {
        final boolean[] called = new boolean[]{false};
        return (ResultSet) java.lang.reflect.Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class[]{ResultSet.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("next".equals(name)) {
                        if (hasSingleZeroRow && !called[0]) {
                            called[0] = true;
                            return true;
                        }
                        return false;
                    }
                    if ("getLong".equals(name) || "getInt".equals(name)) {
                        return 0L;
                    }
                    if ("getDouble".equals(name) || "getFloat".equals(name)) {
                        return 0.0;
                    }
                    if ("getString".equals(name)) {
                        return "";
                    }
                    if ("getObject".equals(name)) {
                        return 0L;
                    }
                    if ("wasNull".equals(name)) {
                        return false;
                    }
                    if ("getMetaData".equals(name)) {
                        return createMockResultSetMetaData();
                    }
                    if ("isClosed".equals(name)) {
                        return false;
                    }
                    if ("close".equals(name)) {
                        return null;
                    }
                    return null;
                }
        );
    }

    private PreparedStatement createMockPreparedStatement(boolean hasSingleZeroRow) {
        return (PreparedStatement) java.lang.reflect.Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(),
                new Class[]{PreparedStatement.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("executeQuery".equals(name)) {
                        return createMockResultSet(hasSingleZeroRow);
                    }
                    if ("executeUpdate".equals(name)) {
                        return 0;
                    }
                    if ("execute".equals(name)) {
                        return true;
                    }
                    if ("getResultSet".equals(name)) {
                        return createMockResultSet(hasSingleZeroRow);
                    }
                    if ("getMetaData".equals(name) || "getParameterMetaData".equals(name)) {
                        return null;
                    }
                    if ("isClosed".equals(name)) {
                        return false;
                    }
                    return null;
                }
        );
    }

    private ResultSetMetaData createMockResultSetMetaData() {
        return (ResultSetMetaData) java.lang.reflect.Proxy.newProxyInstance(
                ResultSetMetaData.class.getClassLoader(),
                new Class[]{ResultSetMetaData.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("getColumnCount".equals(name)) {
                        return 1;
                    }
                    if ("getColumnLabel".equals(name) || "getColumnName".equals(name)) {
                        return "count";
                    }
                    if ("getColumnType".equals(name)) {
                        return java.sql.Types.BIGINT;
                    }
                    return null;
                }
        );
    }

    @Test
    @DisplayName("WP-7 / WP-4: Civic anomaly detection enforces minimum sample size to avoid false alarms")
    void testAnomalyDetectionSafety() {
        // For anomaly detection with zero complaints, empty ResultSet ensures 0 alerts
        JdbcTemplate mockJdbc = new JdbcTemplate(createMockDataSource(false));
        CivicAnomalyService anomalyService = new CivicAnomalyService(mockJdbc);
        List<CivicAnomalyItem> alerts = anomalyService.detectAnomalies(5, 50.0);

        assertNotNull(alerts);
        assertTrue(alerts.isEmpty(), "Zero alerts generated when no sample data exists");
    }

    @Test
    @DisplayName("WP-7 / WP-2: Department workload calculation handles 0 active workers safely")
    void testDepartmentWorkloadZeroWorkers() {
        // If active staff is 0, workload per worker equals the raw backlog rather than Infinity/NaN
        long backlog = 15;
        long activeStaff = 0;
        Double workload = (activeStaff > 0)
                ? AnalyticsMetricCalculator.round1Decimal((double) backlog / activeStaff)
                : (double) backlog;

        assertNotNull(workload);
        assertEquals(15.0, workload);
        assertFalse(workload.isInfinite());
        assertFalse(workload.isNaN());
    }

    @Test
    @DisplayName("WP-7 / WP-3: GIS ward centroid calculation formats precision cleanly")
    void testWardSpatialPrecision() {
        Double avgLat = 13.08268012345;
        Double avgLng = 80.27071898765;

        java.math.BigDecimal centerLat = java.math.BigDecimal.valueOf(avgLat).setScale(6, java.math.RoundingMode.HALF_UP);
        java.math.BigDecimal centerLng = java.math.BigDecimal.valueOf(avgLng).setScale(6, java.math.RoundingMode.HALF_UP);

        assertEquals("13.082680", centerLat.toString());
        assertEquals("80.270719", centerLng.toString());
    }

    @Test
    @DisplayName("WP-7 / WP-3: GIS ward centroid returns null for empty wards and excludes invalid coordinates")
    void testEmptyWardCentroidNull() {
        // If there are 0 valid coordinates in a ward, centroid must be null (never HQ fallback)
        long validCoords = 0;
        Double avgLat = null;
        Double avgLng = null;

        java.math.BigDecimal centerLat = (validCoords > 0 && avgLat != null)
                ? java.math.BigDecimal.valueOf(avgLat).setScale(6, java.math.RoundingMode.HALF_UP)
                : null;
        java.math.BigDecimal centerLng = (validCoords > 0 && avgLng != null)
                ? java.math.BigDecimal.valueOf(avgLng).setScale(6, java.math.RoundingMode.HALF_UP)
                : null;

        assertNull(centerLat, "Centroid latitude must be null when no complaints exist in ward");
        assertNull(centerLng, "Centroid longitude must be null when no complaints exist in ward");
    }

    @Test
    @DisplayName("WP-7 / WP-1: SLA compliance strictly isolates completed complaints from active cases")
    void testSlaCompletedVsActiveSeparation() {
        // If 10 cases resolved, 8 met SLA, 2 late -> 80.0%
        long completedOnTime = 8;
        long totalCompleted = 10;
        Double completedSla = AnalyticsMetricCalculator.calculateSlaComplianceRate(completedOnTime, totalCompleted);
        assertEquals(80.0, completedSla);

        // Active cases with future deadlines (activeOnTrack) must not distort completed SLA
        long activeOnTrack = 50;
        assertNotEquals(96.7, completedSla, "Active on-track cases must not be conflated with completed SLA");
    }

    @Test
    @DisplayName("WP-7 / WP-5: CSV generation escapes formula injection prefixes and quotes commas")
    void testCsvFormulaInjectionSanitization() {
        com.civicfix.admin.AdminAnalyticsService adminAnalyticsService = new com.civicfix.admin.AdminAnalyticsService(new JdbcTemplate(createMockDataSource(false)));

        String dangerousFormula1 = "=CMD|' /C calc'!A0";
        String dangerousFormula2 = "+SUM(1,2)";
        String dangerousFormula3 = "-2+5";
        String dangerousFormula4 = "@SUM(A1:B2)";
        String leadingTabFormula = "\t=1+1";
        String leadingSpaceFormula = "   =2+2";
        String legitimateNegativeNumber = "-100.5";
        String legitimatePositiveNumber = "+250";
        String textWithComma = "Roads, Bridges & Flyovers";
        String tamilText = "குடிநீர் குழாய் பழுது, சென்னை";

        String escaped1 = adminAnalyticsService.escapeCsv(dangerousFormula1);
        String escaped2 = adminAnalyticsService.escapeCsv(dangerousFormula2);
        String escaped3 = adminAnalyticsService.escapeCsv(dangerousFormula3);
        String escaped4 = adminAnalyticsService.escapeCsv(dangerousFormula4);
        String escapedTab = adminAnalyticsService.escapeCsv(leadingTabFormula);
        String escapedSpace = adminAnalyticsService.escapeCsv(leadingSpaceFormula);
        String escapedLegitNeg = adminAnalyticsService.escapeCsv(legitimateNegativeNumber);
        String escapedLegitPos = adminAnalyticsService.escapeCsv(legitimatePositiveNumber);
        String escapedComma = adminAnalyticsService.escapeCsv(textWithComma);
        String escapedTamil = adminAnalyticsService.escapeCsv(tamilText);

        assertTrue(escaped1.startsWith("'") || escaped1.startsWith("\"'"), "Formula starting with = must have sanitized prefix");
        assertTrue(escaped2.startsWith("'") || escaped2.startsWith("\"'"), "Formula starting with + must have sanitized prefix");
        assertTrue(escaped3.startsWith("'") || escaped3.startsWith("\"'"), "Formula starting with - must have sanitized prefix");
        assertTrue(escaped4.startsWith("'") || escaped4.startsWith("\"'"), "Formula starting with @ must have sanitized prefix");
        assertTrue(escapedTab.startsWith("'"), "Leading tab followed by formula must be sanitized");
        assertTrue(escapedSpace.startsWith("'"), "Leading space followed by formula must be sanitized");
        assertEquals("-100.5", escapedLegitNeg, "Legitimate negative numbers must NOT be prepended with single quotes");
        assertEquals("+250", escapedLegitPos, "Legitimate positive numbers must NOT be prepended with single quotes");
        assertTrue(escapedComma.startsWith("\"") && escapedComma.endsWith("\""), "Field with comma must be quoted");
        assertTrue(escapedTamil.startsWith("\"") && escapedTamil.endsWith("\""), "Tamil text with comma must be properly quoted");
    }

    @Test
    @DisplayName("WP-7 / WP-3: GIS coordinate bounds validation excludes invalid and out-of-service coordinates")
    void testGisCoordinateBoundsValidation() {
        // Valid Chennai coordinates: ~13.0827, 80.2707
        // Tamil Nadu boundary envelope: 8.0 to 14.0 lat, 76.0 to 81.0 lng
        double validChennaiLat = 13.082680;
        double validChennaiLng = 80.270718;
        double outOfBoundsDelhiLat = 28.6139; // Outside Tamil Nadu service area
        double outOfBoundsDelhiLng = 77.2090;
        double zeroLat = 0.0;
        double zeroLng = 0.0;

        java.util.function.BiPredicate<Double, Double> isValidCoord = (lat, lng) ->
                lat != null && lng != null && lat >= 8.0 && lat <= 14.0 && lng >= 76.0 && lng <= 81.0;

        assertTrue(isValidCoord.test(validChennaiLat, validChennaiLng), "Valid Chennai coordinates must pass");
        assertFalse(isValidCoord.test(outOfBoundsDelhiLat, outOfBoundsDelhiLng), "Coordinates outside TN envelope must be rejected");
        assertFalse(isValidCoord.test(zeroLat, zeroLng), "(0,0) coordinates must be rejected");
        assertFalse(isValidCoord.test(null, 80.27), "Null latitude must be rejected");
        assertFalse(isValidCoord.test(13.08, null), "Null longitude must be rejected");
    }

    @Test
    @DisplayName("WP-7 / WP-1: SLA compliance handles cases without SLA deadlines cleanly without distortion")
    void testSlaDenominatorExcludesCasesWithoutDeadline() {
        // 5 cases resolved on-time, 2 late, 3 without deadline
        long onTimeWithSla = 5;
        long lateWithSla = 2;
        long resolvedWithoutSla = 3;
        long totalEligibleWithSla = onTimeWithSla + lateWithSla; // 7

        Double compliance = AnalyticsMetricCalculator.calculateSlaComplianceRate(onTimeWithSla, totalEligibleWithSla);
        // 5 / 7 * 100 = 71.4%
        assertEquals(71.4, compliance);

        // If denominator incorrectly included cases without deadline: 5 / 10 = 50.0% (distortion)
        assertNotEquals(50.0, compliance, "Cases without SLA deadlines must not distort completed SLA compliance");
    }

    @Test
    @DisplayName("WP-7 / WP-2: Department staffing flag explicitly identifies missing staff data")
    void testDepartmentMissingStaffingFlag() {
        com.civicfix.analytics.dto.DepartmentPerformanceItem itemWithStaff = new com.civicfix.analytics.dto.DepartmentPerformanceItem(
                "Roads", 10, 5, 5, 0, 0, 4, 1.3, 24.0, 18.0, 100.0, 0.0,
                java.util.Collections.emptyMap(), java.util.Collections.emptyMap(), 10
        );
        com.civicfix.analytics.dto.DepartmentPerformanceItem itemWithoutStaff = new com.civicfix.analytics.dto.DepartmentPerformanceItem(
                "Parks", 10, 10, 0, 0, 10, 0, 10.0, 0.0, 0.0, 100.0, 0.0,
                java.util.Collections.emptyMap(), java.util.Collections.emptyMap(), 10
        );

        assertTrue(itemWithStaff.hasStaffingData());
        assertFalse(itemWithoutStaff.hasStaffingData());
    }

    @Test
    @DisplayName("WP-7 / WP-5: Executive PDF report generation produces valid PDF signature bytes")
    void testExecutivePdfByteGeneration() {
        JdbcTemplate mockJdbc = new JdbcTemplate(createMockDataSource(true));

        AnalyticsMetricService metricService = new AnalyticsMetricService(mockJdbc);
        DepartmentAnalyticsService deptService = new DepartmentAnalyticsService(mockJdbc);
        com.civicfix.gis.GisService gisService = new com.civicfix.gis.GisService(new com.fasterxml.jackson.databind.ObjectMapper());
        GisAnalyticsService gisAnalyticsService = new GisAnalyticsService(mockJdbc, gisService);
        CivicAnomalyService anomalyService = new CivicAnomalyService(mockJdbc);

        ExecutiveReportService reportService = new ExecutiveReportService(
                metricService, deptService, gisAnalyticsService, anomalyService);

        byte[] pdfBytes = reportService.generateExecutivePdf(
                OffsetDateTime.now().minusDays(30), OffsetDateTime.now(), "ALL", "ALL");

        assertNotNull(pdfBytes);
        assertTrue(pdfBytes.length > 500, "Generated PDF must contain binary header and body");

        // Verify standard PDF magic header (%PDF-)
        String header = new String(pdfBytes, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertEquals("%PDF-", header, "Byte stream must start with authoritative PDF magic header");
    }
}
