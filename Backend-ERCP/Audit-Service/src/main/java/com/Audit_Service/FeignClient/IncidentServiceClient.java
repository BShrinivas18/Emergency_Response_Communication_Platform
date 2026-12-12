package com.Audit_Service.FeignClient;

import com.Audit_Service.DTO.IncidentDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "INCIDENT-SERVICE", url = "${ercp.services.incident-url:}",path = "/incidents")
public interface IncidentServiceClient {
    @GetMapping("/{id}")
    public IncidentDTO getIncidentById(@PathVariable int id);
}
