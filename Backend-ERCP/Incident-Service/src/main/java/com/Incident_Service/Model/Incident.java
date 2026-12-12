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
@org.hibernate.annotations.DynamicUpdate
@Entity
@Table(name = "incidents", indexes = {
        @Index(name = "incident_erss_due_idx", columnList = "erss_next_attempt_at"),
        @Index(name = "incident_dispatch_due_idx", columnList = "dispatch_due, incident_id", options = "WHERE dispatch_synced IS NOT TRUE AND erss_request_id IS NULL"),
        @Index(name = "incident_location_due_idx", columnList = "location_due, incident_id", options = "WHERE location_due IS NOT NULL"),
        @Index(name = "incident_contact_due_idx", columnList = "contact_due, incident_id", options = "WHERE contact_due IS NOT NULL")
})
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
    @Column(unique = true)
    private java.util.UUID intakeKey;
    private String requestDigest;
    private Double reportedLatitude;
    private Double reportedLongitude;
    // Private staging fields, cleared as soon as Victim acknowledges the contact.
    private String pendingName;
    private String pendingContact;
    private Double contactLatitude;
    private Double contactLongitude;
    private String contactAddress;
    private java.time.Instant dispatchDue;
    private java.time.Instant locationDue;
    private java.time.Instant contactDue;
    private Integer dispatchAttempts;
    private Integer locationAttempts;
    private Integer contactAttempts;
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
