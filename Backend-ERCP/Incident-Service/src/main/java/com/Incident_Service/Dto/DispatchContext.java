package com.Incident_Service.Dto;

import com.Incident_Service.Enums.IncidentStatus;
import com.Incident_Service.Enums.IncidentType;
import com.Incident_Service.Model.Incident;

public record DispatchContext(int incidentId, int locationId, IncidentType type, IncidentStatus status,
                              LocationDTO incidentLocation, boolean simulatorReport) {
    public DispatchContext(Incident incident, LocationDTO location) {
        this(incident.getIncidentId(), incident.getLocationId(), incident.getType(), incident.getStatus(),
                location, incident.getErssHandoff() != null);
    }
}
