package com.Incident_Service.Model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ErssHandoff {
    public enum State { QUEUED, RETRYING, SIMULATOR_ACKNOWLEDGED }

    @Column(name = "erss_request_id", unique = true)
    private UUID requestId;
    @Column(name = "erss_latitude")
    private Double latitude;
    @Column(name = "erss_longitude")
    private Double longitude;
    @Column(name = "erss_state")
    @Enumerated(EnumType.STRING)
    private State state;
    @Column(name = "erss_attempt_count")
    private Integer attemptCount;
    @Column(name = "erss_next_attempt_at")
    private Instant nextAttemptAt;
    @Column(name = "erss_simulator_reference")
    private String simulatorReference;
    @Column(name = "erss_acknowledged_at")
    private Instant acknowledgedAt;

    public ErssHandoff(UUID requestId, Double latitude, Double longitude, Instant now) {
        this.requestId = requestId;
        this.latitude = latitude;
        this.longitude = longitude;
        state = State.QUEUED;
        attemptCount = 0;
        nextAttemptAt = now;
    }

    public void acknowledged(String reference, Instant now) {
        state = State.SIMULATOR_ACKNOWLEDGED;
        attemptCount++;
        simulatorReference = reference;
        acknowledgedAt = now;
        nextAttemptAt = null;
    }

    public void retry(Instant now) {
        state = State.RETRYING;
        attemptCount++;
        nextAttemptAt = now.plusSeconds(Math.min(60, 1L << Math.min(attemptCount, 6)));
    }
}
