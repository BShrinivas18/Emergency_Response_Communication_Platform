package com.Responder_Service.Controller;

import com.Responder_Service.DTO.IncidentDTO;
import com.Responder_Service.DTO.ResponderDTO;
import com.Responder_Service.Enums.ResponderStatus;
import com.Responder_Service.Enums.ResponderType;
import com.Responder_Service.Model.Responder;
import com.Responder_Service.Service.ResponderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/responders")
public class ResponderController {
    @GetMapping("/{id}/history")
    public java.util.List<com.Responder_Service.Model.ResponderEvent> history(@PathVariable Integer id) {
        return responderService.history(id);
    }

    @Autowired private com.Responder_Service.Service.DispatchService dispatch;
    @Autowired
    private ResponderService responderService;


//    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/create")
    public ResponderDTO createResponder(@RequestBody ResponderDTO responder) {
        return responderService.createResponder(responder);
    }


//    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public List<ResponderDTO> getAllResponders() {
        return responderService.getAllResponders();
    }

//    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/{id}")
    public ResponseEntity<ResponderDTO> getResponderById(@PathVariable Integer id) {
        return responderService.getResponderById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

//    @PreAuthorize("hasRole('ADMIN','RESPONDER')")
    @GetMapping("/status/{status}")
    public ResponseEntity<List<ResponderDTO>> getRespondersByStatus(@PathVariable ResponderStatus status) {
        return ResponseEntity.ok(responderService.getRespondersByStatus(status));
    }

//    @PreAuthorize("hasRole('ADMIN','RESPONDER')")
    @GetMapping("/type/{type}")
    public ResponseEntity<List<ResponderDTO>> getRespondersByType(@PathVariable ResponderType type) {
        return ResponseEntity.ok(responderService.getRespondersByType(type));
    }

//    @PreAuthorize("hasRole('ADMIN','RESPONDER')")
    public record Position(Double latitude,Double longitude) {}
    @PostMapping("/{id}/position")
    public ResponderDTO position(@PathVariable int id, @RequestBody Position p){return responderService.confirmPosition(id,p.latitude(),p.longitude());}

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(@PathVariable int id) { responderService.archive(id); }

    @PutMapping("/{id}")
    public ResponseEntity<ResponderDTO> updateResponder(
            @PathVariable Integer id,
            @RequestBody ResponderDTO responder) {
        return ResponseEntity.ok(responderService.updateResponder(id, responder));
    }

//    @PreAuthorize("hasRole('ADMIN','RESPONDER')")
    @PatchMapping("/{id}/{status}")
    public ResponseEntity<ResponderDTO> updateStatus(
            @PathVariable Integer id,
            @PathVariable ResponderStatus status) {
        return ResponseEntity.ok(responderService.updateStatus(id, status));
    }


    @PostMapping("/assign-responder")
    public ResponseEntity<Void> assignResponder(@RequestBody IncidentDTO incident) {
        dispatch.receive(incident);
        return ResponseEntity.ok().build();
    }

//    @PreAuthorize("hasRole('ADMIN','RESPONDER')")
    @PutMapping("/request-additional/{id}/{type}")
    public ResponseEntity<Void> requestResponder(
            @PathVariable Integer id,
            @PathVariable ResponderType type) {
        throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT, "Use the dispatch board to request qualified resources");
    }

//    @PreAuthorize("hasRole('ADMIN','RESPONDER')")
    @GetMapping("/incident/{incidentId}")
    public List<Responder> getRespondersByIncidentId(@PathVariable Integer incidentId) {
        return responderService.getResponderByIncidentId(incidentId);
    }
    @GetMapping("/name/{name}")
    public Responder getByName(@PathVariable("name") String name) {

        Responder res= responderService.getByName(name);

        return res;
    }




}
