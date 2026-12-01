package com.civicfix.complaint.dto;

import com.civicfix.complaint.ComplaintPriority;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class UpdatePriorityRequest {

    @NotNull(message = "Priority is required.")
    private ComplaintPriority priority;

    @NotBlank(message = "A valid justification reason is required.")
    @Size(min = 5, max = 500, message = "Reason must be between 5 and 500 characters.")
    private String reason;

    private Long version;

    public UpdatePriorityRequest() {}

    public UpdatePriorityRequest(ComplaintPriority priority, String reason, Long version) {
        this.priority = priority;
        this.reason = reason;
        this.version = version;
    }

    public ComplaintPriority getPriority() {
        return priority;
    }

    public void setPriority(ComplaintPriority priority) {
        this.priority = priority;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
