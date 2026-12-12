package com.Incident_Service.Model;

import com.Incident_Service.Dto.LocationDTO;
import com.Incident_Service.Enums.IncidentStatus;
import com.Incident_Service.Enums.IncidentType;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "incidents", indexes = @Index(name = "incident_erss_due_idx", columnList = "erss_next_attempt_at"))
public class Incident {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int incidentId;
    private int locationId;
    private IncidentType type;
    private LocalDateTime timestamp;
    private IncidentStatus status;
    private Integer victimId;
    private String reportedAddress;
    private Boolean dispatchSynced;
    @Column(insertable = false, updatable = false)
    private Boolean receiptAudited;
    @Column(insertable = false, updatable = false)
    private java.time.Instant placeVerifiedAt;
    @Column(insertable = false, updatable = false)
    private String placeVerifiedBy;
    @Column(insertable = false, updatable = false)
    private Boolean verificationAudited;
    @Embedded
    private ErssHandoff erssHandoff;
}
