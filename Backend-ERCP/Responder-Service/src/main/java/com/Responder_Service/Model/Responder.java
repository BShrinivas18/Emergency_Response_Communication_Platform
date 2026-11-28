package com.Responder_Service.Model;

import com.Responder_Service.Enums.ResponderStatus;
import com.Responder_Service.Enums.ResponderType;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Table(name = "responders", indexes = {
        @Index(name = "responder_assignment_candidates_idx", columnList = "status,type,incident_id"),
        @Index(name = "responder_incident_idx", columnList = "incident_id")
})
public class Responder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int responderId;
    private String name;
    @Column(unique = true)
    private String loginName;
    private Boolean archived;
    private LocalDateTime positionConfirmedAt;
    private java.time.LocalDate qualifiedUntil;
    private String stationLocation;
    private ResponderStatus status;
    private ResponderType type;
    private LocalDateTime lastUpdate;
    private Integer locationId;
    private Integer incidentId;
}
