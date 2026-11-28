package com.Responder_Service.DTO;

import com.Responder_Service.Enums.ResponderStatus;
import com.Responder_Service.Enums.ResponderType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ResponderDTO {
    private Integer responderId;
    private String name;
    private String stationLocation;
    private ResponderStatus status;
    private ResponderType type;
    private LocalDateTime lastUpdate;
    private Integer locationId;
    private Integer incidentId;
    private String loginName;
    private LocalDateTime positionConfirmedAt;
    private java.time.LocalDate qualifiedUntil;
}
