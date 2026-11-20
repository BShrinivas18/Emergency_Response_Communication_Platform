package com.Incident_Service.Controller;

import com.Incident_Service.Dto.IncidentDTO;
import com.Incident_Service.Service.ErssIntakeService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "ercp.erss.simulator.enabled", havingValue = "true")
public class ErssSimulatorController {
    private final ErssIntakeService intake;

    public ErssSimulatorController(ErssIntakeService intake) {
        this.intake = intake;
    }

    @PostMapping("/incidents/erss-simulator")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public IncidentDTO submit(@RequestBody ErssIntakeService.Report report) {
        return intake.receive(report);
    }
}
