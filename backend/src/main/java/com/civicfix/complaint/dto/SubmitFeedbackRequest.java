package com.civicfix.complaint.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class SubmitFeedbackRequest {

    @NotNull(message = "Satisfaction rating is required.")
    @Min(value = 1, message = "Rating must be at least 1 star.")
    @Max(value = 5, message = "Rating cannot exceed 5 stars.")
    private Integer rating;

    @Size(max = 1000, message = "Feedback comments cannot exceed 1000 characters.")
    private String comments;

    private Long version;

    public SubmitFeedbackRequest() {}

    public SubmitFeedbackRequest(Integer rating, String comments, Long version) {
        this.rating = rating;
        this.comments = comments;
        this.version = version;
    }

    public Integer getRating() {
        return rating;
    }

    public void setRating(Integer rating) {
        this.rating = rating;
    }

    public String getComments() {
        return comments;
    }

    public void setComments(String comments) {
        this.comments = comments;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
