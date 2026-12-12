package com.Audit_Service.audit;

import java.util.Set;

public enum AuditStage {
    INTAKE("Intake", "Receipt saved and dispatch case opened", "REPORT_FILED", "RECEIVED"),
    TRIAGE("Triage", "Location confirmed, priority assessed and resources requested",
            "TRIAGE_PENDING", "PLACE_VERIFIED", "LOCATION_CONFIRMED", "AWAITING_DISPATCH", "RESOURCE_REQUESTED"),
    ASSIGNMENT("Assignment", "Qualified unit offered the case and acknowledgement recorded",
            "OFFERED", "ASSIGNMENT_OFFERED", "ACCEPTED", "DISPATCHED"),
    RESPONSE("Field response", "Unit departed or arrived on scene", "EN_ROUTE", "ON_SCENE"),
    RESOLUTION("Resolution", "Response completed and resource released", "DONE", "RESOLVED"),
    CLOSURE("Closure", "Dispatcher closed the incident", "CLOSED"),
    EXCEPTION("Exceptions", "Declines, expired offers, retries, duplicates and cancellations",
            "DECLINED", "TIMED_OUT", "REVIEW_REQUIRED", "RETRY_REQUESTED", "DUPLICATE_LINKED", "CANCELLED");

    public final String label;
    public final String description;
    private final Set<String> states;

    AuditStage(String label, String description, String... states) {
        this.label = label;
        this.description = description;
        this.states = Set.of(states);
    }

    public static AuditStage forState(String state) {
        for (AuditStage stage : values()) {
            if (stage.states.contains(state)) return stage;
        }
        throw new IllegalArgumentException("Unmapped audit state: " + state);
    }
}
