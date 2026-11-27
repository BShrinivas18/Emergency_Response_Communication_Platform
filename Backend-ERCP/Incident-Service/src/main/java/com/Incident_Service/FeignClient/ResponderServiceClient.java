package com.Incident_Service.FeignClient;

import com.Incident_Service.Dto.DispatchContext;
import com.Incident_Service.Dto.ResponderDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@FeignClient(name = "RESPONDER-SERVICE",path = "/responders")
public interface ResponderServiceClient {

    @PostMapping("/assign-responder")
    void assignResponder(@RequestBody DispatchContext incident);

    @GetMapping("/incident/{incidentId}")
     public List<ResponderDTO> getRespondersByIncident(@PathVariable int incidentId);
}
