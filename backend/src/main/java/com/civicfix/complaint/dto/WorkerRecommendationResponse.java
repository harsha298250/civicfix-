package com.civicfix.complaint.dto;

import java.util.UUID;

public class WorkerRecommendationResponse {

    private UUID workerId;
    private String fullName;
    private String department;
    private String ward;
    private Double distanceMeters;
    private long activeWorkloadCount;
    private double recommendationScore; // 0.0 - 100.0
    private boolean wardMatch;
    private boolean departmentMatch;
    private String recommendationReason;

    public WorkerRecommendationResponse() {}

    public WorkerRecommendationResponse(
            UUID workerId,
            String fullName,
            String department,
            String ward,
            Double distanceMeters,
            long activeWorkloadCount,
            double recommendationScore,
            boolean wardMatch,
            boolean departmentMatch,
            String recommendationReason) {
        this.workerId = workerId;
        this.fullName = fullName;
        this.department = department;
        this.ward = ward;
        this.distanceMeters = distanceMeters;
        this.activeWorkloadCount = activeWorkloadCount;
        this.recommendationScore = recommendationScore;
        this.wardMatch = wardMatch;
        this.departmentMatch = departmentMatch;
        this.recommendationReason = recommendationReason;
    }

    public UUID getWorkerId() {
        return workerId;
    }

    public void setWorkerId(UUID workerId) {
        this.workerId = workerId;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    public String getWard() {
        return ward;
    }

    public void setWard(String ward) {
        this.ward = ward;
    }

    public Double getDistanceMeters() {
        return distanceMeters;
    }

    public void setDistanceMeters(Double distanceMeters) {
        this.distanceMeters = distanceMeters;
    }

    public long getActiveWorkloadCount() {
        return activeWorkloadCount;
    }

    public void setActiveWorkloadCount(long activeWorkloadCount) {
        this.activeWorkloadCount = activeWorkloadCount;
    }

    public double getRecommendationScore() {
        return recommendationScore;
    }

    public void setRecommendationScore(double recommendationScore) {
        this.recommendationScore = recommendationScore;
    }

    public boolean isWardMatch() {
        return wardMatch;
    }

    public void setWardMatch(boolean wardMatch) {
        this.wardMatch = wardMatch;
    }

    public boolean isDepartmentMatch() {
        return departmentMatch;
    }

    public void setDepartmentMatch(boolean departmentMatch) {
        this.departmentMatch = departmentMatch;
    }

    public String getRecommendationReason() {
        return recommendationReason;
    }

    public void setRecommendationReason(String recommendationReason) {
        this.recommendationReason = recommendationReason;
    }
}
