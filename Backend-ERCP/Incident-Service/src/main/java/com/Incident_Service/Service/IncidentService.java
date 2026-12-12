package com.Incident_Service.Service;

import com.Incident_Service.Dto.*;
import com.Incident_Service.Enums.IncidentStatus;
import com.Incident_Service.Enums.IncidentType;
import com.Incident_Service.FeignClient.LocationServiceClient;
import com.Incident_Service.FeignClient.AuditServiceClient;
import com.Incident_Service.FeignClient.ResponderServiceClient;
import com.Incident_Service.FeignClient.VictimServiceClient;
import com.Incident_Service.Model.ErssHandoff;
import com.Incident_Service.Model.Incident;
import com.Incident_Service.Repository.IncidentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
public class IncidentService {
    @Autowired(required=false)
    private org.ercp.hosted.HostedActivityWindow hostedActivity;

    private final IncidentRepository incidentRepository;
    private final LocationServiceClient locationServiceClient;
    private final ResponderServiceClient responderServiceClient;
    private final VictimServiceClient victimServiceClient;
    private final AuditServiceClient auditServiceClient;


    @Autowired
    public IncidentService(
            IncidentRepository incidentRepository,
            LocationServiceClient locationServiceClient,
            ResponderServiceClient responderServiceClient,
            VictimServiceClient victimServiceClient,
            AuditServiceClient auditServiceClient
    )
    {
        this.incidentRepository = incidentRepository;
        this.locationServiceClient = locationServiceClient;
        this.responderServiceClient = responderServiceClient;
        this.victimServiceClient = victimServiceClient;
        this.auditServiceClient = auditServiceClient;
    }


    public IncidentDTO reportIncident(IncidentDTO dto) {
        if (dto == null || dto.getType() == null) throw new IllegalArgumentException("Incident type required");
        LocationDTO input = dto.getIncidentLocation();
        if (input == null) throw new IllegalArgumentException("Incident location required");
        boolean addressOnly = input.getLatitude() == null && input.getLongitude() == null;
        if (addressOnly && (dto.getType() == IncidentType.SOS_REQUEST || input.getAddress() == null || input.getAddress().isBlank()))
            throw new IllegalArgumentException("A written address or device location is required");
        if (!addressOnly) validateLocation(input);
        String address = dto.getIncidentLocation().getAddress();
        if (address != null && address.length() > 255) throw new IllegalArgumentException("Incident address too long");
        LocationDTO location = addressOnly ? new LocationDTO(0, null, null, input.getAddress().strip()) : determineLocation(input);
        Incident incident = createIncident(dto, location.getLocationId());
        incident.setReportedAddress(address == null || address.isBlank() ? null : address.strip());
        boolean hasName = dto.getVictimName() != null && !dto.getVictimName().isBlank()
                && !"Anonymous".equals(dto.getVictimName());
        boolean hasContact = dto.getVictimContact() != null && !dto.getVictimContact().isBlank();
        if (dto.getType() != IncidentType.SOS_REQUEST && (hasName || hasContact)) {
            LocationDTO victimLocation = dto.getVictimLocation() == null || addressOnly || dto.getVictimLocation().equals(input)
                    ? location : determineLocation(dto.getVictimLocation());
            incident.setVictimId(handleVictimInformation(dto, victimLocation.getLocationId() > 0 ? victimLocation.getLocationId() : null));
        }
        // Repository transaction commits before any downstream dispatch/logging call.
        incident = incidentRepository.saveAndFlush(incident);
        IncidentDTO receipt = baseReceipt(incident);
        receipt.setIncidentLocation(withReportedAddress(location, incident));
        // Best effort only. A durable retry/outbox is a separately reviewed follow-up.
        try { logIncident(incident); }
        catch (RuntimeException e) { log.warn("Incident stored; audit delivery not confirmed"); }
        try { if (!addressOnly) registerDispatch(incident,location); }
        catch (RuntimeException e) { log.warn("Incident stored; dispatch not confirmed"); }
        return receipt;
    }

    private void validateLocation(LocationDTO location) {
        if (location == null || location.getLatitude() == null || location.getLongitude() == null
                || !Double.isFinite(location.getLatitude()) || !Double.isFinite(location.getLongitude())
                || Math.abs(location.getLatitude()) > 90 || Math.abs(location.getLongitude()) > 180) {
            throw new IllegalArgumentException("Valid incident coordinates required");
        }
    }

    private Incident createIncident(IncidentDTO dto, int incidentLocation) {
        Incident incident = new Incident();
        incident.setType(dto.getType());
        incident.setTimestamp(LocalDateTime.now());
        incident.setStatus(IncidentStatus.NEW);  // This is where status is set


        incident.setLocationId(incidentLocation);
        return incident;
    }

    private LocationDTO determineLocation(LocationDTO location) {
        validateLocation(location);
        try {
            // First, check if location already exists
            Optional<LocationDTO> existingLocation = locationServiceClient.findByLatitudeAndLongitude(
                    location.getLatitude(),
                    location.getLongitude()
            );

            // If location exists, return the existing location
            if (existingLocation.isPresent()) {
                return existingLocation.get();
            }
            // If no existing location, create a new one
            LocationDTO newLocation = new LocationDTO();
            newLocation.setLatitude(location.getLatitude());
            newLocation.setLongitude(location.getLongitude());
            newLocation.setAddress(location.getAddress());

            LocationDTO savedLocation = locationServiceClient.createLocation(newLocation);

            newLocation.setLocationId(savedLocation.getLocationId());
            return savedLocation;

        } catch (Exception e) {
            throw new RuntimeException("Location determination failed: " + e.getMessage(), e);
        }
    }

    private Integer handleVictimInformation(IncidentDTO dto, Integer victimLocation) {
        VictimDTO victim = new VictimDTO();
        victim.setName(dto.getVictimName());
        victim.setContactInfo(dto.getVictimContact());
        victim.setLocationId(victimLocation);
        return victimServiceClient.createVictim(victim).getVictimId();
    }

    private void logIncident(Incident incident) {
        LogDTO log = new LogDTO();
        log.setStatusUpdate("Incident stored; responder assignment unconfirmed");
        log.setTimestamp(LocalDateTime.now());
        log.setIncidentId(incident.getIncidentId());
        auditServiceClient.createLog(log);
    }

    public Optional<DispatchContext> getDispatchContext(int id) {
        return incidentRepository.findById(id).map(incident -> new DispatchContext(incident, null));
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
                             String address, boolean simulator) {}

    public List<BoardReport> boardReports() {
        // The polling board uses intake data. Personal details and live assignments are separate reads.
        return incidentRepository.findAll().stream()
                .map(i -> new BoardReport(i.getIncidentId(), i.getType(), i.getTimestamp(),
                        i.getReportedAddress(), i.getErssHandoff() != null))
                .toList();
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
        if (incident.getLocationId() <= 0) return new LocationDTO(0, null, null, incident.getReportedAddress());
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
        incident.setLocationId(location.getLocationId());
        registerDispatch(incident,location);
    }

    private void registerDispatch(Incident incident, LocationDTO location) {
        responderServiceClient.assignResponder(new DispatchContext(incident, location));
        incidentRepository.synced(incident.getIncidentId(),incident.getLocationId());
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString="${ercp.intake-sync-ms:5000}",initialDelay=15000)
    public void syncDispatch() {
        if (hostedActivity != null && !hostedActivity.active()) return;
        for(Incident incident:incidentRepository.pendingDispatch()) {
            try { registerDispatch(incident,null); }
            catch(RuntimeException e){ log.warn("Dispatch intake still pending for incident {}",incident.getIncidentId()); }
        }
    }

    private LocationDTO withReportedAddress(LocationDTO location, Incident incident) {
        if (incident.getReportedAddress() == null) return location;
        return new LocationDTO(location.getLocationId(), location.getLatitude(), location.getLongitude(),
                incident.getReportedAddress());
    }
}
