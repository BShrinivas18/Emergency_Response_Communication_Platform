package com.Incident_Service.Dto;

import com.Incident_Service.Model.ErssHandoff;

import java.time.Instant;

public record ErssHandoffDTO(ErssHandoff.State state, String simulatorReference, Instant acknowledgedAt) {
    public ErssHandoffDTO(ErssHandoff handoff) {
        this(handoff.getState(), handoff.getSimulatorReference(), handoff.getAcknowledgedAt());
    }
}
