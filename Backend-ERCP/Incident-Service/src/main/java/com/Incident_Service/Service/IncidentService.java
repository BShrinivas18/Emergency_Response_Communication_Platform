package com.Incident_Service.Service;

import com.Incident_Service.Dto.*;
import com.Incident_Service.Enums.IncidentStatus;
import com.Incident_Service.Enums.IncidentType;
import com.Incident_Service.FeignClient.LocationServiceClient;
import java.util.UUID;
import com.Incident_Service.FeignClient.ResponderServiceClient;
import com.Incident_Service.FeignClient.VictimServiceClient;
import com.Incident_Service.Model.ErssHandoff;
import com.Incident_Service.Model.Incident;
import com.Incident_Service.Repository.IncidentRepository;
import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class IncidentService {
    private final IncidentRepository incidentRepository;
    private final LocationServiceClient locationServiceClient;
    private final ResponderServiceClient responderServiceClient;
    private final VictimServiceClient victimServiceClient;
    private final IntakeStore intake;


    @Autowired
    public IncidentService(
            IncidentRepository incidentRepository,
            LocationServiceClient locationServiceClient,
            ResponderServiceClient responderServiceClient,
            VictimServiceClient victimServiceClient,
            IntakeStore intake
    )
    {
        this.incidentRepository = incidentRepository;
        this.locationServiceClient = locationServiceClient;
        this.responderServiceClient = responderServiceClient;
        this.victimServiceClient = victimServiceClient;
        this.intake = intake;
    }


    public IncidentDTO reportIncident(IncidentDTO dto, UUID key) {
        return intake.receive(dto, key);
    }

    LocationDTO determineLocation(LocationDTO point) {
        IntakeStore.validatePoint(point);
        try {
            return locationServiceClient.resolvePoint(point);
        } catch (feign.FeignException.NotFound missingRoute) {
            // A rolling deployment may still route a peer request to the previous API.
            return locationServiceClient.findByLatitudeAndLongitude(point.getLatitude(), point.getLongitude())
                    .orElseGet(() -> locationServiceClient.createLocation(
                            new LocationDTO(0, point.getLatitude(), point.getLongitude(), point.getAddress())));
        }
    }

    public Optional<DispatchContext> getDispatchContext(int id) {
        return incidentRepository.findById(id).map(incident -> new DispatchContext(incident, IntakeStore.reportedPoint(incident)));
    }

    public IncidentStatus getIncidentStatus(Integer id) {
        return incidentRepository.findById(id).map(Incident::getStatus).orElse(null);
    }

    public List<IncidentDTO> getAllIncidents() {
        return incidentRepository.findAll().stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    public record BoardReport(int incidentId, IncidentType type, LocalDateTime timestamp,
                             String address, boolean simulator, String dispatchDelivery) {}

    public List<BoardReport> boardReports() {
        // The polling board uses intake data. Personal details and live assignments are separate reads.
        return incidentRepository.findAll().stream()
                .map(i -> new BoardReport(i.getIncidentId(), i.getType(), i.getTimestamp(),
                        i.getReportedAddress(), i.getErssHandoff() != null, deliveryState(i)))
                .toList();
    }

    private String deliveryState(Incident incident) {
        if (incident.getErssHandoff() != null) return "SIMULATOR";
        if (Boolean.TRUE.equals(incident.getDispatchSynced())) return "DELIVERED";
        return incident.getDispatchAttempts() == null ? "PENDING" : "AWAITING_ACK";
    }

    public Optional<IncidentDTO> getIncidentById(Integer id) {

        return incidentRepository.findById(id).map(this::convertToDTO);
    }
    public List<IncidentDTO> getIncidentsByStatus(IncidentStatus status) {
        return incidentRepository.findByStatus(status).stream()
                .map(this::convertToDTO)
                .collect(Collectors.toList());
    }

    public void updateIncidentStatus(int incidentId, IncidentStatus status) {

        Incident incident = incidentRepository.findById(incidentId).orElseThrow(()-> new RuntimeException("Incident not found"));
        if (incident.getErssHandoff() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Platform dispatch is unavailable for simulator reports");
        }
        incident.setStatus(status);


        incidentRepository.save(incident);
    }

    public void deleteIncident(Integer id) {
        incidentRepository.deleteById(id);
    }

    public List<IncidentDTO> getIncidentsByVictimId(Integer victimId) {
        return incidentRepository.findByVictimId(victimId).stream()
                .map(incident -> {
                    IncidentDTO dto = baseReceipt(incident);
                    dto.setIncidentLocation(readLocation(incident));
//                    dto.setIncidentLocationId(incident.getLocationId());
                    dto.setVictimId(incident.getVictimId());
                    return dto;
                })
                .collect(Collectors.toList());
    }

    private IncidentDTO convertToDTO(Incident incident) {
        IncidentDTO dto = baseReceipt(incident);
        if (incident.getErssHandoff() != null) return dto;
        dto.setIncidentLocation(readLocation(incident));

        // Fetch additional details from other services
        if (incident.getVictimId() != null) {
            VictimDTO victim = victimServiceClient.getVictimById(incident.getVictimId());
            dto.setVictimId(victim.getVictimId());
            dto.setVictimName(victim.getName());
            dto.setVictimContact(victim.getContactInfo());


            dto.setVictimLocation(victim.getLocationId() == null ? dto.getIncidentLocation() : locationServiceClient.getLocationById(victim.getLocationId()));

        }
        // Fetch responders for this incident
        List<ResponderDTO> responders = responderServiceClient.getRespondersByIncident(incident.getIncidentId());
        dto.setResponderIds(responders.stream()
                .map(ResponderDTO::getResponderId)
                .collect(Collectors.toList()));

        return dto;
    }

    static IncidentDTO baseReceipt(Incident incident) {
        IncidentDTO dto = new IncidentDTO();
        dto.setIncidentId(incident.getIncidentId());
        dto.setType(incident.getType());
        dto.setTimestamp(incident.getTimestamp());
        dto.setStatus(incident.getStatus());
        ErssHandoff handoff = incident.getErssHandoff();
        if (handoff != null) {
            dto.setIncidentLocation(new LocationDTO(0, handoff.getLatitude(), handoff.getLongitude(), incident.getReportedAddress()));
            dto.setErssHandoff(new ErssHandoffDTO(handoff));
        }
        return dto;
    }

    private LocationDTO readLocation(Incident incident) {
        if (incident.getLocationId() <= 0) return IntakeStore.reportedPoint(incident);
        return withReportedAddress(locationServiceClient.getLocationById(incident.getLocationId()), incident);
    }

    public void confirmPlace(int incidentId, int placeId, String actor) {
        Incident incident = incidentRepository.findById(incidentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (incident.getErssHandoff() != null || incident.getStatus() != IncidentStatus.NEW)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Incident cannot be assigned");
        LocationDTO place = locationServiceClient.getVerifiedPlace(placeId);
        LocationDTO location = determineLocation(place);
        if (incident.getLocationId() != location.getLocationId()
                && incidentRepository.confirmPending(incidentId, location.getLocationId(), IncidentStatus.NEW, java.time.Instant.now(), actor) != 1)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Incident location changed");
    }

    private LocationDTO withReportedAddress(LocationDTO location, Incident incident) {
        if (incident.getReportedAddress() == null) return location;
        return new LocationDTO(location.getLocationId(), location.getLatitude(), location.getLongitude(),
                incident.getReportedAddress());
    }
}
