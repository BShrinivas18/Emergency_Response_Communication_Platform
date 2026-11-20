package com.Incident_Service.Service;

import com.Incident_Service.Enums.IncidentType;

import java.time.LocalDateTime;
import java.util.UUID;

public interface ErssTransport {
    record Submission(UUID requestId, int incidentId, IncidentType type, LocalDateTime reportedAt,
                      Double latitude, Double longitude, String landmark) {}

    String submit(Submission submission) throws Unavailable;

    class Unavailable extends Exception {}
}
