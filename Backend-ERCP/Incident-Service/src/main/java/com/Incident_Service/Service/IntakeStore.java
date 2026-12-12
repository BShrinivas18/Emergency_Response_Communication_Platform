package com.Incident_Service.Service;

import com.Incident_Service.Dto.IncidentDTO;
import com.Incident_Service.Dto.LocationDTO;
import com.Incident_Service.Enums.IncidentStatus;
import com.Incident_Service.Enums.IncidentType;
import com.Incident_Service.Model.Incident;
import com.Incident_Service.Repository.IncidentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class IntakeStore {
    private final IncidentRepository incidents;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public IntakeStore(IncidentRepository incidents, JdbcTemplate db, ObjectMapper json) {
        this.incidents = incidents;
        this.db = db;
        this.json = json;
    }

    @Transactional
    public IncidentDTO receive(IncidentDTO report, UUID key) {
        if (report == null || report.getType() == null || report.getIncidentLocation() == null)
            throw new IllegalArgumentException("Incident type and location required");
        LocationDTO point = report.getIncidentLocation();
        String address = clean(point.getAddress());
        boolean gps = point.getLatitude() != null || point.getLongitude() != null;
        if (gps) validatePoint(point);
        else if (address == null || report.getType() == IncidentType.SOS_REQUEST)
            throw new IllegalArgumentException("Location required");

        Incident incident = new Incident();
        incident.setReportedAddress(address);
        incident.setReportedLatitude(point.getLatitude());
        incident.setReportedLongitude(point.getLongitude());
        incident.setType(report.getType());
        if (report.getType() != IncidentType.SOS_REQUEST) {
            String name = clean(report.getVictimName());
            String contact = clean(report.getVictimContact());
            if ((name != null && !"Anonymous".equals(name)) || contact != null) {
                incident.setPendingName(name);
                incident.setPendingContact(contact);
                LocationDTO other = report.getVictimLocation();
                if (gps && other != null && !other.equals(point)) {
                    validatePoint(other);
                    incident.setContactLatitude(other.getLatitude());
                    incident.setContactLongitude(other.getLongitude());
                    incident.setContactAddress(clean(other.getAddress()));
                }
                incident.setContactDue(Instant.now());
            }
        }
        if (key != null) {
            String digest = digest(incident);
            db.query("SELECT pg_advisory_xact_lock(?)", rs -> {}, key.getMostSignificantBits() ^ key.getLeastSignificantBits());
            Incident prior = incidents.findByIntakeKey(key).orElse(null);
            if (prior != null) {
                if (!digest.equals(prior.getRequestDigest()))
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Request key already used for another report");
                return receipt(prior);
            }
            incident.setIntakeKey(key);
            incident.setRequestDigest(digest);
        }
        incident.setTimestamp(LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        incident.setStatus(IncidentStatus.NEW);
        incident.setDispatchSynced(false);
        incident.setDispatchDue(Instant.now());
        if (gps) incident.setLocationDue(Instant.now());
        return receipt(incidents.saveAndFlush(incident));
    }

    private String digest(Incident i) {
        var fields = Arrays.asList(i.getType(), i.getReportedLatitude(), i.getReportedLongitude(), i.getReportedAddress(),
                i.getPendingName(), i.getPendingContact(), i.getContactLatitude(), i.getContactLongitude(), i.getContactAddress());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(fields)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static void validatePoint(LocationDTO point) {
        if (point == null || point.getLatitude() == null || point.getLongitude() == null
                || !Double.isFinite(point.getLatitude()) || !Double.isFinite(point.getLongitude())
                || Math.abs(point.getLatitude()) > 90 || Math.abs(point.getLongitude()) > 180)
            throw new IllegalArgumentException("Valid coordinates required");
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) return null;
        value = value.strip();
        if (value.length() > 255) throw new IllegalArgumentException("Field too long");
        return value;
    }

    static LocationDTO reportedPoint(Incident i) {
        return new LocationDTO(i.getLocationId(), i.getReportedLatitude(), i.getReportedLongitude(), i.getReportedAddress());
    }

    private static IncidentDTO receipt(Incident i) {
        IncidentDTO dto = IncidentService.baseReceipt(i);
        dto.setStatus(IncidentStatus.NEW);
        dto.setIncidentLocation(new LocationDTO(0, i.getReportedLatitude(), i.getReportedLongitude(), i.getReportedAddress()));
        return dto;
    }
}
