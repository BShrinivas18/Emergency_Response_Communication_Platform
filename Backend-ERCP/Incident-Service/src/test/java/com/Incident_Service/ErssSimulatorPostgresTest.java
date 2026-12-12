package com.Incident_Service;

import com.Incident_Service.Enums.IncidentType;
import com.Incident_Service.Service.IntakeDelivery.Kind;
import com.Incident_Service.FeignClient.LocationServiceClient;
import com.Incident_Service.FeignClient.AuditServiceClient;
import com.Incident_Service.FeignClient.ResponderServiceClient;
import com.Incident_Service.FeignClient.VictimServiceClient;
import com.Incident_Service.Service.ErssHandoffWorker;
import com.Incident_Service.Service.ErssTransport;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "ERSS_TEST_POSTGRES", matches = "true")
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "ercp.intake-initial-ms=3600000",
        "ercp.audit.poll-ms=3600000",
        "ercp.erss.simulator.enabled=true",
        "ercp.erss.simulator.poll-delay-ms=3600000",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/ercp_ersstest_incident",
        "spring.datasource.username=ercp_dev"
})
@AutoConfigureMockMvc
class ErssSimulatorPostgresTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired ErssHandoffWorker worker;
    @Autowired com.Incident_Service.Service.IntakeDelivery delivery;
    @MockitoBean ErssTransport transport;
    @MockitoBean LocationServiceClient locations;
    @MockitoBean VictimServiceClient victims;
    @MockitoBean ResponderServiceClient responders;
    @MockitoBean AuditServiceClient logs;

    @Test void concurrentLandmarkOnlyReportsReuseTheCommittedReceipt() throws Exception {
        UUID key = UUID.randomUUID();
        String report = "{\"address\":\"  Training site  \"}";
        var ready = new CountDownLatch(1);
        var threads = Executors.newFixedThreadPool(2);
        int incidentId;
        try {
            var first = threads.submit(() -> { ready.await(); return accept(key, report); });
            var second = threads.submit(() -> { ready.await(); return accept(key, report); });
            ready.countDown();
            incidentId = first.get(15, TimeUnit.SECONDS);
            assertEquals(incidentId, second.get(15, TimeUnit.SECONDS));
        } finally {
            threads.shutdownNow();
        }
        try {
            submit(key, "{\"address\":\"Different place\"}").andExpect(status().isConflict());
            mvc.perform(get("/incidents/{id}", incidentId)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.incidentLocation.address").value("Training site"))
                    .andExpect(jsonPath("$.erssHandoff.state").value("QUEUED"));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM incidents WHERE erss_request_id = ?", Integer.class, key));
            verifyNoInteractions(transport, locations, victims, responders, logs);
        } finally {
            jdbc.update("DELETE FROM incidents WHERE erss_request_id = ?", key);
        }
    }

    @Test void unavailableSimulatorRetainsTheJobAndOnlyAcknowledgesAfterRecovery() throws Exception {
        UUID key = UUID.randomUUID();
        when(transport.submit(any())).thenThrow(new ErssTransport.Unavailable()).thenReturn("SIM-" + key);
        int incidentId = accept(key, "{\"latitude\":12,\"longitude\":77}");
        try {
            worker.deliverNext();
            mvc.perform(get("/incidents/{id}", incidentId)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.erssHandoff.state").value("RETRYING"))
                    .andExpect(jsonPath("$.erssHandoff.simulatorReference").doesNotExist());
            verify(transport).submit(argThat(report -> report.requestId().equals(key)
                    && report.incidentId() == incidentId && report.type() == IncidentType.SOS_REQUEST
                    && report.latitude() == 12 && report.longitude() == 77));
            jdbc.update("UPDATE incidents SET erss_next_attempt_at = CURRENT_TIMESTAMP WHERE incident_id = ?", incidentId);
            worker.deliverNext();
            mvc.perform(get("/incidents/{id}", incidentId)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.erssHandoff.state").value("SIMULATOR_ACKNOWLEDGED"))
                    .andExpect(jsonPath("$.erssHandoff.simulatorReference").value("SIM-" + key))
                    .andExpect(jsonPath("$.erssHandoff.acknowledgedAt").isNotEmpty())
                    .andExpect(jsonPath("$.status").value("NEW"))
                    .andExpect(jsonPath("$.responderIds").isEmpty());
            verifyNoInteractions(locations, victims, responders, logs);
        } finally {
            jdbc.update("DELETE FROM incidents WHERE erss_request_id = ?", key);
        }
    }

    @Test void invalidLocationDoesNotQueueAnIncident() throws Exception {
        UUID key = UUID.randomUUID();
        submit(key, "{\"latitude\":12}").andExpect(status().isBadRequest());
        submit(key, "{\"latitude\":0,\"longitude\":181}").andExpect(status().isBadRequest());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM incidents WHERE erss_request_id = ?", Integer.class, key));
    }

    private ResultActions report(UUID key, String body) throws Exception {
        return mvc.perform(post("/incidents/create").contentType("application/json")
                .header("Idempotency-Key", key.toString()).content(body));
    }

    @Test void concurrentPublicRetriesReturnOneCommittedReceipt() throws Exception {
        UUID key = UUID.randomUUID();
        String body = "{\"type\":\"FIRE\",\"incidentLocation\":{\"address\":\"North gate\"}}";
        var start = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            java.util.concurrent.Callable<String> send = () -> {
                start.await();
                return report(key, body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            };
            var first = pool.submit(send);
            var second = pool.submit(send);
            start.countDown();
            assertEquals(json.readTree(first.get(15, TimeUnit.SECONDS)), json.readTree(second.get(15, TimeUnit.SECONDS)));
            report(key, body.replace("North", "South")).andExpect(status().isConflict());
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM incidents WHERE intake_key=?", Integer.class, key));
            verifyNoInteractions(locations, responders, victims);
        } finally {
            jdbc.update("DELETE FROM incidents WHERE intake_key=?", key);
        }
    }

    @Test void verifiesWrittenAddressWhenLocationServesThePreviousApi() throws Exception {
        UUID key = UUID.randomUUID();
        var point = new com.Incident_Service.Dto.LocationDTO(0, 12.0, 77.0, "Synthetic verification");
        var saved = new com.Incident_Service.Dto.LocationDTO(21, 12.0, 77.0, "Synthetic verification");
        when(locations.getVerifiedPlace(1)).thenReturn(point);
        when(locations.resolvePoint(any())).thenThrow(org.mockito.Mockito.mock(feign.FeignException.NotFound.class));
        when(locations.findByLatitudeAndLongitude(12.0, 77.0)).thenReturn(java.util.Optional.of(saved));
        try {
            int id = json.readTree(report(key, "{\"type\":\"FIRE\",\"incidentLocation\":{\"address\":\"Synthetic verification\"}}")
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("incidentId").asInt();
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/incidents/{id}/verified-place/1", id)
                    .header("X-ERCP-Actor", "test-dispatcher")).andExpect(status().isNoContent());
            assertEquals(21, jdbc.queryForObject("SELECT location_id FROM incidents WHERE incident_id=?", Integer.class, id));
            delivery.deliverNext(Kind.DISPATCH);
            verify(responders).assignResponder(argThat(d -> d.incidentId()==id && d.locationId()==21));
        } finally {
            jdbc.update("DELETE FROM incidents WHERE intake_key=?", key);
        }
    }

    @Test void slowPeersCannotPreventReceiptAndEachDeliveryLaneRecovers() throws Exception {
        UUID key = UUID.randomUUID();
        String body = """
                {"type":"FIRE","incidentLocation":{"latitude":12,"longitude":77,"address":"Demo gate"},
                 "victimContact":"synthetic callback"}
                """;
        var point = new com.Incident_Service.Dto.LocationDTO(17, 12.0, 77.0, "Demo gate");
        when(locations.resolvePoint(any())).thenThrow(new RuntimeException("offline")).thenReturn(point);
        org.mockito.Mockito.doThrow(new RuntimeException("lost acknowledgement")).doNothing()
                .when(responders).assignResponder(any());
        when(victims.attachContact(org.mockito.ArgumentMatchers.anyInt(), any()))
                .thenThrow(new RuntimeException("offline")).thenReturn(87);
        try {
            int id = json.readTree(report(key, body).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.victimContact").isEmpty())
                    .andReturn().getResponse().getContentAsString()).path("incidentId").asInt();
            verifyNoInteractions(locations, responders, victims);
            delivery.deliverNext(Kind.LOCATION);
            delivery.deliverNext(Kind.DISPATCH);
            assertEquals(true, jdbc.queryForObject("SELECT dispatch_due>now() AND location_due>now() AND victim_id IS NULL FROM incidents WHERE incident_id=?", Boolean.class, id));
            jdbc.update("UPDATE incidents SET dispatch_due=now() WHERE incident_id=?", id);
            delivery.deliverNext(Kind.DISPATCH);
            verify(responders, org.mockito.Mockito.times(2)).assignResponder(argThat(d -> d.incidentId()==id && d.locationId()==0));
            assertEquals(true, jdbc.queryForObject("SELECT dispatch_synced FROM incidents WHERE incident_id=?", Boolean.class, id));
            jdbc.update("UPDATE incidents SET location_due=now() WHERE incident_id=?", id);
            delivery.deliverNext(Kind.LOCATION);
            delivery.deliverNext(Kind.CONTACT);
            delivery.deliverNext(Kind.DISPATCH);
            verify(responders).assignResponder(argThat(d -> d.incidentId()==id && d.locationId()==17));
            jdbc.update("UPDATE incidents SET contact_due=now() WHERE incident_id=?", id);
            delivery.deliverNext(Kind.CONTACT);
            assertEquals(true, jdbc.queryForObject("""
                    SELECT victim_id=87 AND pending_contact IS NULL AND location_due IS NULL
                    AND contact_due IS NULL AND dispatch_synced FROM incidents WHERE incident_id=?
                    """, Boolean.class, id));
            report(key, body).andExpect(status().isCreated()).andExpect(jsonPath("$.incidentId").value(id));
        } finally {
            jdbc.update("DELETE FROM incidents WHERE intake_key=?", key);
        }
    }

    private int accept(UUID key, String location) throws Exception {
        String response = submit(key, location).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.erssHandoff.state").value("QUEUED"))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("incidentId").asInt();
    }

    private ResultActions submit(UUID key, String location) throws Exception {
        return mvc.perform(post("/incidents/erss-simulator").contentType("application/json")
                .content("""
                        {"requestId":"%s","type":"SOS_REQUEST","incidentLocation":%s}
                        """.formatted(key, location)));
    }
}
