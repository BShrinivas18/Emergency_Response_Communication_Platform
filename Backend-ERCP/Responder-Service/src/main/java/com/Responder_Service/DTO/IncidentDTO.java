package com.Responder_Service.DTO;

import com.Responder_Service.Enums.IncidentStatus;
import com.Responder_Service.Enums.IncidentType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class IncidentDTO {
    private int incidentId;
    private int locationId;
    private IncidentType type;
    private LocalDateTime timestamp;
    private IncidentStatus status;
    private LocationDTO incidentLocation;
    private boolean simulatorReport;
}
