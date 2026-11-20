package com.Incident_Service.Service;

import com.Incident_Service.Model.ErssHandoff;
import com.Incident_Service.Model.Incident;
import com.Incident_Service.Repository.IncidentRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@ConditionalOnProperty(name = "ercp.erss.simulator.enabled", havingValue = "true")
public class ErssHandoffWorker {
    private final IncidentRepository incidents;
    private final ErssTransport transport;

    public ErssHandoffWorker(IncidentRepository incidents, ErssTransport transport) {
        this.incidents = incidents;
        this.transport = transport;
    }

    @Scheduled(fixedDelayString = "${ercp.erss.simulator.poll-delay-ms:500}")
    @Transactional
    public void deliverNext() {
        incidents.lockNextErssHandoff().ifPresent(this::deliver);
    }

    private void deliver(Incident incident) {
        ErssHandoff handoff = incident.getErssHandoff();
        var submission = new ErssTransport.Submission(handoff.getRequestId(), incident.getIncidentId(),
                incident.getType(), incident.getTimestamp(), handoff.getLatitude(), handoff.getLongitude(),
                incident.getReportedAddress());
        try {
            String reference = transport.submit(submission);
            handoff.acknowledged(reference, Instant.now());
        } catch (ErssTransport.Unavailable e) {
            handoff.retry(Instant.now());
        }
    }
}
