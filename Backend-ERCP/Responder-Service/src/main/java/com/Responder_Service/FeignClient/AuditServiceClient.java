package com.Responder_Service.FeignClient;

import com.Responder_Service.DTO.LogDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "AUDIT-SERVICE", url = "${ercp.services.audit-url:}",path = "")
public interface AuditServiceClient {
    @PostMapping("/audit/internal/events")
    void appendAudit(@RequestBody java.util.List<org.ercp.audit.AuditPoint> points);

    @PostMapping("/logs")
    public void createLog( @RequestBody LogDTO log);
}
