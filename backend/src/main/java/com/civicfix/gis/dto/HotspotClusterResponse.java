package com.civicfix.gis.dto;

import java.math.BigDecimal;
import java.util.Map;

public class HotspotClusterResponse {

    private String clusterId;
    private BigDecimal centerLat;
    private BigDecimal centerLng;
    private String ward;
    private int complaintCount;
    private double severityScore;
    private Map<String, Integer> categoryDistribution;
    private Map<String, Integer> priorityDistribution;
    private int criticalCount;
    private int highCount;

    public HotspotClusterResponse() {}

    public HotspotClusterResponse(String clusterId, BigDecimal centerLat, BigDecimal centerLng, String ward,
                                  int complaintCount, double severityScore,
                                  Map<String, Integer> categoryDistribution,
                                  Map<String, Integer> priorityDistribution,
                                  int criticalCount, int highCount) {
        this.clusterId = clusterId;
        this.centerLat = centerLat;
        this.centerLng = centerLng;
        this.ward = ward;
        this.complaintCount = complaintCount;
        this.severityScore = severityScore;
        this.categoryDistribution = categoryDistribution;
        this.priorityDistribution = priorityDistribution;
        this.criticalCount = criticalCount;
        this.highCount = highCount;
    }

    public String getClusterId() {
        return clusterId;
    }

    public void setClusterId(String clusterId) {
        this.clusterId = clusterId;
    }

    public BigDecimal getCenterLat() {
        return centerLat;
    }

    public void setCenterLat(BigDecimal centerLat) {
        this.centerLat = centerLat;
    }

    public BigDecimal getCenterLng() {
        return centerLng;
    }

    public void setCenterLng(BigDecimal centerLng) {
        this.centerLng = centerLng;
    }

    public String getWard() {
        return ward;
    }

    public void setWard(String ward) {
        this.ward = ward;
    }

    public int getComplaintCount() {
        return complaintCount;
    }

    public void setComplaintCount(int complaintCount) {
        this.complaintCount = complaintCount;
    }

    public double getSeverityScore() {
        return severityScore;
    }

    public void setSeverityScore(double severityScore) {
        this.severityScore = severityScore;
    }

    public Map<String, Integer> getCategoryDistribution() {
        return categoryDistribution;
    }

    public void setCategoryDistribution(Map<String, Integer> categoryDistribution) {
        this.categoryDistribution = categoryDistribution;
    }

    public Map<String, Integer> getPriorityDistribution() {
        return priorityDistribution;
    }

    public void setPriorityDistribution(Map<String, Integer> priorityDistribution) {
        this.priorityDistribution = priorityDistribution;
    }

    public int getCriticalCount() {
        return criticalCount;
    }

    public void setCriticalCount(int criticalCount) {
        this.criticalCount = criticalCount;
    }

    public int getHighCount() {
        return highCount;
    }

    public void setHighCount(int highCount) {
        this.highCount = highCount;
    }
}
