package com.Responder_Service.DTO;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class LocationDTO {
    private int locationId;
    private Double latitude;
    private Double longitude;
    private String address;

}
