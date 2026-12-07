package com.civicfix.admin;

import com.civicfix.admin.dto.analytics.*;
import com.civicfix.analytics.AnalyticsMetricService;
import com.civicfix.analytics.CivicAnomalyService;
import com.civicfix.analytics.DepartmentAnalyticsService;
import com.civicfix.analytics.ExecutiveReportService;
import com.civicfix.analytics.GisAnalyticsService;
import com.civicfix.analytics.MunicipalMetricSummary;
import com.civicfix.analytics.dto.CivicAnomalyItem;
import com.civicfix.analytics.dto.DepartmentPerformanceItem;
import com.civicfix.analytics.dto.WardSpatialAnalyticsItem;
import com.civicfix.common.ApiResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;

@RestController
@RequestMapping("/api/admin/analytics")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAnalyticsController {

    private final AdminAnalyticsService analyticsService;
    private final AnalyticsMetricService metricService;
    private final DepartmentAnalyticsService departmentService;
    private final GisAnalyticsService gisAnalyticsService;
    private final CivicAnomalyService anomalyService;
    private final ExecutiveReportService reportService;

    @org.springframework.beans.factory.annotation.Autowired
    public AdminAnalyticsController(
            AdminAnalyticsService analyticsService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) AnalyticsMetricService metricService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) DepartmentAnalyticsService departmentService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) GisAnalyticsService gisAnalyticsService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) CivicAnomalyService anomalyService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) ExecutiveReportService reportService
    ) {
        this.analyticsService = analyticsService;
        this.metricService = metricService;
        this.departmentService = departmentService;
        this.gisAnalyticsService = gisAnalyticsService;
        this.anomalyService = anomalyService;
        this.reportService = reportService;
    }

    public AdminAnalyticsController(AdminAnalyticsService analyticsService) {
        this(analyticsService, null, null, null, null, null);
    }

    /**
     * WP-1: Standardized Municipal Decision Intelligence Summary Endpoint
     */
    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<MunicipalMetricSummary>> getMunicipalSummary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endDate,
            @RequestParam(required = false) String ward,
            @RequestParam(required = false) String category,
            @RequestParam(required = false, defaultValue = "SUBMISSION_COHORT") String cohortBasis
    ) {
        if (metricService != null) {
            MunicipalMetricSummary summary = metricService.computeMunicipalSummary(startDate, endDate, ward, category, cohortBasis);
            return ResponseEntity.ok(ApiResponse.success(summary));
        }
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    /**
     * WP-2: Department Performance & Comparative Workload Intelligence Endpoint
     */
    @GetMapping("/departments")
    public ResponseEntity<ApiResponse<List<DepartmentPerformanceItem>>> getDepartmentPerformance(
            @RequestParam(required = false) String department,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endDate
    ) {
        if (departmentService != null) {
            List<DepartmentPerformanceItem> items = departmentService.getDepartmentPerformance(department, startDate, endDate);
            return ResponseEntity.ok(ApiResponse.success(items));
        }
        return ResponseEntity.ok(ApiResponse.success(Collections.emptyList()));
    }

    /**
     * WP-3: GIS Spatial Analytics & Ward Boundary Heatmaps Endpoint
     */
    @GetMapping("/spatial/wards")
    public ResponseEntity<ApiResponse<List<WardSpatialAnalyticsItem>>> getWardSpatialAnalytics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endDate,
            @RequestParam(required = false) String category
    ) {
        if (gisAnalyticsService != null) {
            List<WardSpatialAnalyticsItem> items = gisAnalyticsService.getWardSpatialAnalytics(startDate, endDate, category);
            return ResponseEntity.ok(ApiResponse.success(items));
        }
        return ResponseEntity.ok(ApiResponse.success(Collections.emptyList()));
    }

    /**
     * WP-4: Civic Trend Analysis & Early Warning Anomaly Alerts Endpoint
     */
    @GetMapping("/anomalies")
    public ResponseEntity<ApiResponse<List<CivicAnomalyItem>>> getCivicAnomalies(
            @RequestParam(required = false, defaultValue = "5") Integer minSample,
            @RequestParam(required = false, defaultValue = "50.0") Double surgeThreshold
    ) {
        if (anomalyService != null) {
            List<CivicAnomalyItem> alerts = anomalyService.detectAnomalies(minSample, surgeThreshold);
            return ResponseEntity.ok(ApiResponse.success(alerts));
        }
        return ResponseEntity.ok(ApiResponse.success(Collections.emptyList()));
    }

    /**
     * WP-5: Multi-Format Executive PDF Briefing Export Endpoint
     */
    @GetMapping("/export/pdf")
    public ResponseEntity<byte[]> exportExecutivePdf(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endDate,
            @RequestParam(required = false) String ward,
            @RequestParam(required = false) String department
    ) {
        if (reportService != null) {
            byte[] pdfBytes = reportService.generateExecutivePdf(startDate, endDate, ward, department);
            String filename = "civicfix_executive_briefing_" + System.currentTimeMillis() + ".pdf";
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE)
                    .body(pdfBytes);
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/staff-performance")
    public ResponseEntity<ApiResponse<List<StaffPerformanceItem>>> getStaffPerformance(
            @RequestParam(required = false) String department,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endDate
    ) {
        List<StaffPerformanceItem> items = analyticsService.getStaffPerformance(department, startDate, endDate);
        return ResponseEntity.ok(ApiResponse.success(items));
    }

    @GetMapping("/area-performance")
    public ResponseEntity<ApiResponse<List<AreaPerformanceItem>>> getAreaPerformance(
            @RequestParam(required = false) String ward,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endDate
    ) {
        List<AreaPerformanceItem> items = analyticsService.getAreaPerformance(ward, startDate, endDate);
        return ResponseEntity.ok(ApiResponse.success(items));
    }

    @GetMapping("/category-performance")
    public ResponseEntity<ApiResponse<List<CategoryPerformanceItem>>> getCategoryPerformance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endDate
    ) {
        List<CategoryPerformanceItem> items = analyticsService.getCategoryPerformance(startDate, endDate);
        return ResponseEntity.ok(ApiResponse.success(items));
    }

    @GetMapping("/monthly")
    public ResponseEntity<ApiResponse<List<MonthlyAnalyticsItem>>> getMonthlyAnalytics(
            @RequestParam(required = false) Integer year
    ) {
        List<MonthlyAnalyticsItem> items = analyticsService.getMonthlyAnalytics(year);
        return ResponseEntity.ok(ApiResponse.success(items));
    }

    @GetMapping("/yearly")
    public ResponseEntity<ApiResponse<List<YearlyAnalyticsItem>>> getYearlyAnalytics() {
        List<YearlyAnalyticsItem> items = analyticsService.getYearlyAnalytics();
        return ResponseEntity.ok(ApiResponse.success(items));
    }

    @GetMapping("/export/csv")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(defaultValue = "staff") String reportType,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String ward,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endDate
    ) {
        String csv = analyticsService.generateCsv(reportType, department, ward, year, startDate, endDate);
        byte[] bytes = csv.getBytes(java.nio.charset.StandardCharsets.UTF_8);

        String safeReportType = (reportType == null || reportType.isBlank())
                ? "report"
                : reportType.toLowerCase().replaceAll("[^a-z0-9_-]", "_");
        String filename = "civicfix_analytics_" + safeReportType + "_" + System.currentTimeMillis() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8")
                .body(bytes);
    }
}
