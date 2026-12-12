package com.Incident_Service;

import com.Incident_Service.Enums.IncidentType;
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
