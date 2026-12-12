package com.Responder_Service.Service;

import com.Responder_Service.DTO.IncidentDTO;
import com.Responder_Service.DTO.LocationDTO;
import com.Responder_Service.DTO.LogDTO;
import com.Responder_Service.DTO.ResponderDTO;
import com.Responder_Service.Enums.IncidentStatus;
import com.Responder_Service.Enums.IncidentType;
import com.Responder_Service.Enums.ResponderStatus;
import com.Responder_Service.Enums.ResponderType;
import com.Responder_Service.FeignClient.IncidentServiceClient;
import com.Responder_Service.FeignClient.LocationServiceClient;
import com.Responder_Service.FeignClient.AuditServiceClient;
import com.Responder_Service.Model.Responder;
import com.Responder_Service.Model.ResponderEvent;
import com.Responder_Service.Repository.ResponderEventRepository;
import com.Responder_Service.Repository.ResponderRepository;
import com.Responder_Service.Repository.ResponderRepository.AssignmentCandidate;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@Slf4j
@RequiredArgsConstructor
public class ResponderService {
    private static final int DISPATCH_LOCK_NAMESPACE = 0x45524350;

    private final ResponderEventRepository events;
    private final ResponderRepository responderRepository;
    private final LocationServiceClient locationServiceClient;
    private final IncidentServiceClient incidentServiceClient;
    private final AuditServiceClient auditServiceClient;
    private final JdbcTemplate jdbc;

    public List<ResponderEvent> history(Integer id) {
        return events.findByResponderIdOrderByIdAsc(id);
    }

    private void record(int responderId, Integer incidentId, String kind, ResponderStatus previous, ResponderStatus status) {
        var attributes = RequestContextHolder.getRequestAttributes();
        String actor = "SYSTEM";
        if (attributes instanceof ServletRequestAttributes servlet) {
            String forwarded = servlet.getRequest().getHeader("X-ERCP-Actor");
            if (forwarded != null && !forwarded.isBlank()) actor = forwarded;
        }
        events.save(new ResponderEvent(responderId, incidentId, kind,
                previous == null ? null : previous.name(), status.name(), actor));
    }

    public Responder getByName(String name) {
        return responderRepository.findByName(name);
    }

    @Transactional
    public ResponderDTO createResponder(ResponderDTO dto) {
        validateProfile(dto);
        Responder responder = new Responder();
        String login = dto.getLoginName() == null ? dto.getName() : dto.getLoginName();
        if (login == null || login.isBlank() || login.length() > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Login name required");
        login = login.strip();
        if (responderRepository.countLogins(login) != 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Login already used");
        responder.setLoginName(login);
        responder.setName(dto.getName());
        responder.setQualifiedUntil(dto.getQualifiedUntil());
        responder.setStationLocation(dto.getStationLocation());
        responder.setType(dto.getType());
        responder.setStatus(ResponderStatus.AVAILABLE);
        responder.setLastUpdate(LocalDateTime.now());
        if (dto.getLocationId() != null) {
            LocationDTO location = locationServiceClient.getLocationById(dto.getLocationId());
            responder.setLocationId(location.getLocationId());
            responder.setPositionConfirmedAt(LocalDateTime.now());
        }
        Responder saved = responderRepository.save(responder);
        record(saved.getResponderId(), null, "CREATED", null, saved.getStatus());
        return convertToDTO(saved);
    }

    public Optional<ResponderDTO> getResponderById(Integer id) {
        return responderRepository.findById(id).filter(r -> !Boolean.TRUE.equals(r.getArchived())).map(ResponderService::convertToDTO);
    }

    public List<ResponderDTO> getAllResponders() {
        return responderRepository.findAll().stream().filter(r -> !Boolean.TRUE.equals(r.getArchived())).map(ResponderService::convertToDTO).toList();
    }

    public List<ResponderDTO> getRespondersByStatus(ResponderStatus status) {
        return responderRepository.findByStatus(status).stream()
                .filter(r -> !Boolean.TRUE.equals(r.getArchived()) && (status != ResponderStatus.AVAILABLE || r.getIncidentId() == null)).map(ResponderService::convertToDTO).toList();
    }

    public List<ResponderDTO> getRespondersByType(ResponderType type) {
        return responderRepository.findByType(type).stream().filter(r -> !Boolean.TRUE.equals(r.getArchived())).map(ResponderService::convertToDTO).toList();
    }

    @Transactional
    public ResponderDTO updateResponder(Integer id, ResponderDTO dto) {
        validateProfile(dto);
        Responder responder = responderRepository.findForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Responder not found"));
        if (Boolean.TRUE.equals(responder.getArchived())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (responder.getLoginName() == null) responder.setLoginName(responder.getName());
        if (dto.getLocationId() != null && !java.util.Objects.equals(responder.getLocationId(), dto.getLocationId())) {
            locationServiceClient.getLocationById(dto.getLocationId());
            responder.setPositionConfirmedAt(LocalDateTime.now());
        }
        if (responder.getIncidentId() != null && dto.getType() != responder.getType())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Release the active assignment first");
        responder.setQualifiedUntil(dto.getQualifiedUntil());
        if (dto.getStatus() != responder.getStatus()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Responder status changed. Reload the profile before saving.");
        }
        responder.setName(dto.getName());
        responder.setStationLocation(dto.getStationLocation());
        responder.setType(dto.getType());
        responder.setLastUpdate(LocalDateTime.now());
        responder.setLocationId(dto.getLocationId());
        Responder saved = responderRepository.save(responder);
        record(saved.getResponderId(), saved.getIncidentId(), "PROFILE_UPDATED", saved.getStatus(), saved.getStatus());
        return convertToDTO(saved);
    }

    @Transactional
    public ResponderDTO updateStatus(Integer id, ResponderStatus status) {
        Responder responder = responderRepository.findForUpdate(id)
                .orElseThrow(() -> new IllegalArgumentException("Responder not found"));
        if (Boolean.TRUE.equals(responder.getArchived())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (status == null || status == ResponderStatus.ASSIGNED) throw new IllegalArgumentException("Invalid duty transition");
        if (responder.getIncidentId()!=null && Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from dispatch_slots where responder_id=? and state in ('OFFERED','ACCEPTED','EN_ROUTE','ON_SCENE'))",Boolean.class,id)))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Use the current assignment action");
        ResponderStatus previous = responder.getStatus();
        Integer incidentId = responder.getIncidentId();
        if ((status == ResponderStatus.ON_ROUTE || status == ResponderStatus.ON_SCENE
                || status == ResponderStatus.REACHED_LOCATION) && incidentId == null) {
            throw new IllegalArgumentException("No assigned incident");
        }
        responder.setStatus(status);
        responder.setLastUpdate(LocalDateTime.now());
        if (status == ResponderStatus.AVAILABLE || status == ResponderStatus.NOT_AVAILABLE
                || status == ResponderStatus.OFF_DUTY || status == ResponderStatus.OFFLINE) {
            responder.setIncidentId(null);
        }
        responderRepository.save(responder);
        record(id, incidentId, "STATUS_CHANGED", previous, status);
        if (incidentId != null) {
            afterCommit(() -> {
                if (status == ResponderStatus.ON_ROUTE || status == ResponderStatus.ON_SCENE
                        || status == ResponderStatus.REACHED_LOCATION) {
                    try {
                        IncidentDTO incident = incidentServiceClient.getDispatchContext(incidentId);
                        if (incident != null && !incident.isSimulatorReport() && incident.getStatus() == IncidentStatus.NEW) {
                            incidentServiceClient.updateIncidentStatus(incidentId, IncidentStatus.IN_PROGRESS);
                        }
                    } catch (RuntimeException e) {
                        log.warn("Incident progress update not confirmed for incident {}", incidentId);
                    }
                }
                sendLog(incidentId, "Responder " + id + " status changed to " + status);
            });
        }
        return convertToDTO(responder);
    }

    @Transactional
    public void assignAppropriateResponder(IncidentDTO incident) {
        if (!isDispatchable(incident) || incident.getType() == null) return;
        int incidentId = incident.getIncidentId();
        // Serialize primary dispatch retries for this incident independently of other incidents.
        jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", rs -> {}, DISPATCH_LOCK_NAMESPACE, incidentId);
        if (responderRepository.existsByIncidentId(incidentId)
                || events.existsByIncidentIdAndEventType(incidentId, "ASSIGNED")) return;

        ResponderType type = getRequiredResponderType(incident.getType());
        Set<ResponderType> types = type == ResponderType.POLICE_OFFICER
                ? Set.of(type) : Set.of(type, ResponderType.POLICE_OFFICER);
        assignNearest(incident, type, types, "ASSIGNED");
    }

    @Transactional
    public boolean requestAdditionalResponders(Integer incidentId, ResponderType requiredType) {
        IncidentDTO incident;
        try {
            incident = incidentServiceClient.getDispatchContext(incidentId);
        } catch (FeignException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident not found", e);
        }
        if (!isDispatchable(incident)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Incident is unavailable for platform dispatch");
        }
        boolean assigned = assignNearest(incident, requiredType, Set.of(requiredType), "ADDITIONAL_ASSIGNMENT");
        afterCommit(() -> sendLog(incidentId, assigned
                ? "Additional responder assigned for type " + requiredType
                : "No additional responder available for type " + requiredType));
        return assigned;
    }

    @org.springframework.beans.factory.annotation.Value("${ercp.spatial.enabled:false}")
    private boolean spatialEnabled;

    private static boolean isDispatchable(IncidentDTO incident) {
        return incident != null && incident.getIncidentId() > 0 && !incident.isSimulatorReport() && (incident.getLocationId() > 0 || validCoordinates(incident.getIncidentLocation()))
                && (incident.getStatus() == IncidentStatus.NEW || incident.getStatus() == IncidentStatus.IN_PROGRESS);
    }

    private boolean assignNearest(IncidentDTO incident, ResponderType preferredType, Set<ResponderType> types, String eventType) {
        List<AssignmentCandidate> candidates = responderRepository
                .findByStatusAndIncidentIdIsNullAndTypeIn(ResponderStatus.AVAILABLE, types);
        if (candidates.isEmpty()) return false;

        Map<Integer, Double> distanceScores = proximityScores(incident, candidates);
        Comparator<AssignmentCandidate> order = Comparator
                .comparing((AssignmentCandidate candidate) -> candidate.getType() != preferredType)
                .thenComparingDouble(candidate -> candidate.getLocationId() == null ? Double.POSITIVE_INFINITY
                        : distanceScores.getOrDefault(candidate.getLocationId(), Double.POSITIVE_INFINITY))
                .thenComparingInt(AssignmentCandidate::getResponderId);
        LocalDateTime assignedAt = LocalDateTime.now();
        for (AssignmentCandidate candidate : candidates.stream().sorted(order).toList()) {
            int locationId = candidate.getLocationId() == null ? 0 : candidate.getLocationId();
            int responderId = candidate.getResponderId();
            // Recheck eligibility after ranking, which may race another dispatcher.
            if (responderRepository.claim(responderId, incident.getIncidentId(), assignedAt,
                    ResponderStatus.ASSIGNED, ResponderStatus.AVAILABLE, candidate.getType(), locationId) == 1) {
                record(responderId, incident.getIncidentId(), eventType, ResponderStatus.AVAILABLE, ResponderStatus.ASSIGNED);
                return true;
            }
        }
        return false;
    }

    Map<Integer, Double> proximityScores(IncidentDTO incident, List<AssignmentCandidate> candidates) {
        LocationDTO source = incident.getIncidentLocation();
        if (spatialEnabled && !validCoordinates(source) && incident.getLocationId()>0) {
            try { source=locationServiceClient.getLocationById(incident.getLocationId()); }
            catch(RuntimeException e){ log.warn("Dispatch coordinates unavailable for incident {}",incident.getIncidentId()); }
        }
        boolean needsSource = !validCoordinates(source);
        if (needsSource && incident.getLocationId() <= 0) return Map.of();

        Set<Integer> ids = new HashSet<>();
        for (AssignmentCandidate candidate : candidates) {
            Integer locationId = candidate.getLocationId();
            if (locationId != null && locationId > 0) ids.add(locationId);
        }
        if (ids.isEmpty()) return Map.of();
        if (spatialEnabled && !needsSource) {
            try {
                Map<Integer, Double> distances = new HashMap<>();
                for (var distance : locationServiceClient.distances(new LocationServiceClient.DistanceRequest(source.getLatitude(), source.getLongitude(), ids)))
                    distances.put(distance.locationId(), distance.metres());
                return distances;
            } catch (RuntimeException e) {
                log.warn("Spatial lookup unavailable; using stored coordinates");
            }
        }
        if (needsSource) ids.add(incident.getLocationId());

        List<LocationDTO> locations;
        try {
            locations = locationServiceClient.findByIds(ids);
        } catch (RuntimeException e) {
            log.warn("Location lookup unavailable for incident {}; using capability and responder ID", incident.getIncidentId());
            return Map.of();
        }
        if (locations == null || locations.isEmpty()) return Map.of();
        if (needsSource) {
            source = locations.stream().filter(point -> point.getLocationId() == incident.getLocationId())
                    .findFirst().orElse(null);
        }
        if (!validCoordinates(source)) return Map.of();

        Map<Integer, Double> scores = new HashMap<>();
        for (LocationDTO target : locations) {
            if (validCoordinates(target)) scores.put(target.getLocationId(), haversineScore(source, target));
        }
        return scores;
    }

    private static boolean validCoordinates(LocationDTO point) {
        return point != null && point.getLatitude() != null && point.getLongitude() != null
                && Math.abs(point.getLatitude()) <= 90 && Math.abs(point.getLongitude()) <= 180;
    }

    private static double haversineScore(LocationDTO source, LocationDTO target) {
        double firstLatitude = Math.toRadians(source.getLatitude());
        double secondLatitude = Math.toRadians(target.getLatitude());
        double latSine = Math.sin((secondLatitude - firstLatitude) / 2);
        double lonSine = Math.sin(Math.toRadians(target.getLongitude() - source.getLongitude()) / 2);
        // Ranking by the haversine term avoids computing a full distance for every station.
        return latSine * latSine + Math.cos(firstLatitude) * Math.cos(secondLatitude) * lonSine * lonSine;
    }

    private static void afterCommit(Runnable task) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            task.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { task.run(); }
        });
    }

    private void sendLog(int incidentId, String message) {
        LogDTO entry = new LogDTO();
        entry.setStatusUpdate(message);
        entry.setTimestamp(LocalDateTime.now());
        entry.setIncidentId(incidentId);
        try {
            auditServiceClient.createLog(entry);
        } catch (RuntimeException e) {
            log.warn("External log delivery not confirmed for incident {}", incidentId);
        }
    }

    static ResponderType getRequiredResponderType(IncidentType incidentType) {
        return switch (incidentType) {
            case MEDICAL_EMERGENCY, TRAFFIC_ACCIDENT -> ResponderType.PARAMEDIC;
            case FIRE -> ResponderType.FIREFIGHTER;
            case NATURAL_DISASTER -> ResponderType.RESCUE_TEAM;
            case HAZMAT -> ResponderType.HAZMAT_SPECIALIST;
            default -> ResponderType.POLICE_OFFICER;
        };
    }

    private static ResponderDTO convertToDTO(Responder responder) {
        return new ResponderDTO(responder.getResponderId(), responder.getName(), responder.getStationLocation(),
                responder.getStatus(), responder.getType(), responder.getLastUpdate(), responder.getLocationId(),
                responder.getIncidentId(), responder.getLoginName() == null ? responder.getName() : responder.getLoginName(),
                responder.getPositionConfirmedAt(), responder.getQualifiedUntil());
    }

    @Transactional
    public ResponderDTO confirmPosition(int id, Double latitude, Double longitude) {
        Responder r=responderRepository.findForUpdate(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(Boolean.TRUE.equals(r.getArchived())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(latitude!=null || longitude!=null) {
            LocationDTO point=new LocationDTO(0,latitude,longitude,r.getStationLocation());
            if(!validCoordinates(point)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid position");
            r.setLocationId(locationServiceClient.savePoint(point).getLocationId());
        } else if(r.getLocationId()==null) throw new ResponseStatusException(HttpStatus.CONFLICT,"No current response point");
        r.setPositionConfirmedAt(LocalDateTime.now());
        record(id,r.getIncidentId(),"POSITION_CONFIRMED",r.getStatus(),r.getStatus());
        return convertToDTO(r);
    }

    @Transactional
    public void archive(int id) {
        Responder r = responderRepository.findForUpdate(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (Boolean.TRUE.equals(r.getArchived())) return;
        if (r.getIncidentId() != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Release the active assignment first");
        if (r.getLoginName() == null) r.setLoginName(r.getName());
        record(id, null, "ARCHIVED", r.getStatus(), ResponderStatus.OFF_DUTY);
        r.setArchived(true);
        r.setStatus(ResponderStatus.OFF_DUTY);
    }

    private static void validateProfile(ResponderDTO profile) {
        if (profile.getName() == null || profile.getName().isBlank() || profile.getName().length() > 255
                || profile.getType() == null || profile.getStationLocation() == null
                || profile.getStationLocation().isBlank() || profile.getStationLocation().length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a responder name, station and capability");
        }
    }

    public List<Responder> getResponderByIncidentId(Integer incidentId) {
        return responderRepository.findByIncidentId(incidentId).stream()
                .filter(r -> r.getStatus() != ResponderStatus.AVAILABLE).toList();
    }
}

