package com.Incident_Service.Service;

import com.Incident_Service.Dto.IncidentDTO;
import com.Incident_Service.Dto.LocationDTO;
import com.Incident_Service.Enums.IncidentStatus;
import com.Incident_Service.Enums.IncidentType;
import com.Incident_Service.Model.ErssHandoff;
import com.Incident_Service.Model.Incident;
import com.Incident_Service.Repository.IncidentRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "ercp.erss.simulator.enabled", havingValue = "true")
public class ErssIntakeService {
    public record Report(UUID requestId, IncidentType type, LocationDTO incidentLocation) {}

    private final IncidentRepository incidents;
    private final JdbcTemplate jdbc;

    public ErssIntakeService(IncidentRepository incidents, JdbcTemplate jdbc) {
        this.incidents = incidents;
        this.jdbc = jdbc;
    }

    @Transactional
    public IncidentDTO receive(Report report) {
        if (report == null || report.requestId() == null || report.type() == null || report.incidentLocation() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A request ID, incident type, and location are required");
        }
        LocationDTO location = report.incidentLocation();
        Double latitude = coordinate(location.getLatitude(), 90);
        Double longitude = coordinate(location.getLongitude(), 180);
        String address = location.getAddress() == null ? "" : location.getAddress().strip();
        if ((latitude == null) != (longitude == null) || (latitude == null && address.isEmpty()) || address.length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide a valid coordinate pair or a landmark");
        }
        String landmark = address.isEmpty() ? null : address;

        // Requests sharing an idempotency key must wait for the first transaction to commit.
        UUID key = report.requestId();
        jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> {}, key.getMostSignificantBits() ^ key.getLeastSignificantBits());
        Incident prior = incidents.findByErssHandoffRequestId(key).orElse(null);
        if (prior != null) {
            ErssHandoff handoff = prior.getErssHandoff();
            if (prior.getType() != report.type() || !Objects.equals(prior.getReportedAddress(), landmark)
                    || !Objects.equals(handoff.getLatitude(), latitude) || !Objects.equals(handoff.getLongitude(), longitude)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This request ID is already associated with a different report");
            }
            return IncidentService.baseReceipt(prior);
        }

        Incident incident = new Incident();
        incident.setType(report.type());
        incident.setStatus(IncidentStatus.NEW);
        incident.setTimestamp(LocalDateTime.now());
        incident.setReportedAddress(landmark);
        // The incident row also carries the durable handoff job, committed with the receipt.
        incident.setErssHandoff(new ErssHandoff(key, latitude, longitude, Instant.now()));
        return IncidentService.baseReceipt(incidents.saveAndFlush(incident));
    }

    private Double coordinate(Double value, double limit) {
        if (value == null) return null;
        if (!Double.isFinite(value) || Math.abs(value) > limit) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Coordinates are out of range");
        }
        return value == 0 ? 0.0 : value;
    }
}
