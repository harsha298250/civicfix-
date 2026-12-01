package com.civicfix.complaint.dto;

public class ConfirmResolutionRequest {

    private Long version;
    private String notes;
    private Integer satisfactionRating;
    private String feedbackComments;

    public ConfirmResolutionRequest() {}

    public ConfirmResolutionRequest(Long version, String notes) {
        this.version = version;
        this.notes = notes;
    }

    public ConfirmResolutionRequest(Long version, String notes, Integer satisfactionRating, String feedbackComments) {
        this.version = version;
        this.notes = notes;
        this.satisfactionRating = satisfactionRating;
        this.feedbackComments = feedbackComments;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public Integer getSatisfactionRating() {
        return satisfactionRating;
    }

    public void setSatisfactionRating(Integer satisfactionRating) {
        this.satisfactionRating = satisfactionRating;
    }

    public String getFeedbackComments() {
        return feedbackComments;
    }

    public void setFeedbackComments(String feedbackComments) {
        this.feedbackComments = feedbackComments;
    }
}

