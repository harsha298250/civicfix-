package com.civicfix.complaint.dto;

import com.civicfix.complaint.ComplaintStatusHistory;

import java.time.OffsetDateTime;
import java.util.UUID;

public class ComplaintHistoryResponse {

    private UUID id;
    private String previousStatus;
    private String newStatus;
    private String changedByName;
    private String actorRole;
    private String eventType;
    private String notes;
    private OffsetDateTime timestamp;

    public ComplaintHistoryResponse() {}

    public static ComplaintHistoryResponse fromEntity(ComplaintStatusHistory h) {
        ComplaintHistoryResponse resp = new ComplaintHistoryResponse();
        resp.setId(h.getId());
        resp.setPreviousStatus(h.getPreviousStatus());
        resp.setNewStatus(h.getNewStatus());
        resp.setChangedByName(h.getChangedByName());
        if (h.getChangedByUser() != null && !h.getChangedByUser().getRoles().isEmpty()) {
            resp.setActorRole(h.getChangedByUser().getRoles().iterator().next().getName().name());
        }
        resp.setNotes(h.getNotes());
        resp.setTimestamp(h.getCreatedAt());

        // Derive semantic event type for timeline presentation
        String notes = h.getNotes() != null ? h.getNotes() : "";
        if (notes.startsWith("Priority updated")) {
            resp.setEventType("PRIORITY_CHANGE");
        } else if ("REOPENED".equalsIgnoreCase(h.getNewStatus())) {
            resp.setEventType("REOPENED");
        } else if ("RESOLVED".equalsIgnoreCase(h.getNewStatus())) {
            resp.setEventType("RESOLVED");
        } else if ("ASSIGNED".equalsIgnoreCase(h.getNewStatus())) {
            resp.setEventType("ASSIGNED");
        } else if ("IN_PROGRESS".equalsIgnoreCase(h.getNewStatus())) {
            resp.setEventType("IN_PROGRESS");
        } else if ("RESOLUTION_SUBMITTED".equalsIgnoreCase(h.getNewStatus())) {
            resp.setEventType("EVIDENCE_SUBMITTED");
        } else if ("PENDING_CITIZEN_CONFIRMATION".equalsIgnoreCase(h.getNewStatus())) {
            resp.setEventType("RESOLUTION_VERIFIED");
        } else if (h.getPreviousStatus() == null) {
            resp.setEventType("SUBMITTED");
        } else if (h.getPreviousStatus().equalsIgnoreCase(h.getNewStatus())) {
            resp.setEventType("NOTE");
        } else {
            resp.setEventType("STATUS_CHANGE");
        }

        return resp;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getPreviousStatus() {
        return previousStatus;
    }

    public void setPreviousStatus(String previousStatus) {
        this.previousStatus = previousStatus;
    }

    public String getNewStatus() {
        return newStatus;
    }

    public void setNewStatus(String newStatus) {
        this.newStatus = newStatus;
    }

    public String getChangedByName() {
        return changedByName;
    }

    public void setChangedByName(String changedByName) {
        this.changedByName = changedByName;
    }

    public String getActorRole() {
        return actorRole;
    }

    public void setActorRole(String actorRole) {
        this.actorRole = actorRole;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public OffsetDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(OffsetDateTime timestamp) {
        this.timestamp = timestamp;
    }
}
