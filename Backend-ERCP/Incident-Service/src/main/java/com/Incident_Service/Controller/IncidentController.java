package com.Incident_Service.Controller;

import com.Incident_Service.Dto.DispatchContext;
import com.Incident_Service.Dto.IncidentDTO;
import com.Incident_Service.Enums.IncidentStatus;
import com.Incident_Service.Model.Incident;
import com.Incident_Service.Service.IncidentService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;

@RestController
@RequestMapping("/incidents")
public class IncidentController {


    private final IncidentService incidentService;

    @Autowired
    public IncidentController(IncidentService incidentService) {
        this.incidentService = incidentService;
    }

//    @PreAuthorize("hasRole('USER')")
    @PutMapping("/{id}/verified-place/{placeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmPlace(@PathVariable int id, @PathVariable int placeId, @RequestHeader("X-ERCP-Actor") String actor) {
        incidentService.confirmPlace(id, placeId, actor);
    }

    @PostMapping("/create")
//
    public ResponseEntity<?> createIncident(@RequestBody IncidentDTO incident,
                                            @RequestHeader(value="Idempotency-Key", required=false) java.util.UUID key) {
        try {

            IncidentDTO response = incidentService.reportIncident(incident, key);
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Collections.singletonMap("error", "Invalid incident type or coordinates"));
        } catch (org.springframework.web.server.ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(Collections.singletonMap("error", e.getReason()));
        } catch (Exception e) {
            return ResponseEntity
                    .status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Collections.singletonMap("error", "Incident receipt not confirmed"));
        }
    }


    //    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public List<IncidentDTO> getAllIncidents() {
        return incidentService.getAllIncidents();
    }

    @GetMapping("/board")
    public List<IncidentService.BoardReport> boardReports() {
        return incidentService.boardReports();
    }

//    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/{id}")
    public ResponseEntity<IncidentDTO> getIncidentById(@PathVariable Integer id) {

        return incidentService.getIncidentById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}/dispatch-context")
    public ResponseEntity<DispatchContext> getDispatchContext(@PathVariable int id) {
        return ResponseEntity.of(incidentService.getDispatchContext(id));
    }

//    @PreAuthorize("hasRole('USER')")
    @GetMapping("incident/status/{id}")
    public ResponseEntity<IncidentStatus> getIncidentStatus(@PathVariable Integer id) {
        return ResponseEntity.ok(incidentService.getIncidentStatus(id));
    }

//    @PreAuthorize("hasRole('ADMIN','RESPONDER')")
    @GetMapping("/status/{status}")
    public ResponseEntity<List<IncidentDTO>> getIncidentsByStatus(@PathVariable IncidentStatus status) {
        return ResponseEntity.ok(incidentService.getIncidentsByStatus(status));
    }

//    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/victim/{victimId}")
    public ResponseEntity<List<IncidentDTO>> getIncidentsByVictimId(@PathVariable Integer victimId) {
        return ResponseEntity.ok(incidentService.getIncidentsByVictimId(victimId));
    }

//    @PreAuthorize("hasRole('ADMIN','RESPONDER')")
    @PutMapping("/{id}/status")
    public void updateIncidentStatus(@PathVariable int id, @RequestParam IncidentStatus status) {
        incidentService.updateIncidentStatus(id, status);
    }

//    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteIncident(@PathVariable Integer id) {
        incidentService.deleteIncident(id);
        return ResponseEntity.noContent().build();
    }

}
