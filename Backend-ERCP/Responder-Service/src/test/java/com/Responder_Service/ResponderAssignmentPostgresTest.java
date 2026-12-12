package com.Responder_Service;

import com.Responder_Service.DTO.IncidentDTO;
import com.Responder_Service.DTO.LocationDTO;
import com.Responder_Service.Enums.IncidentStatus;
import com.Responder_Service.Enums.IncidentType;
import com.Responder_Service.Enums.ResponderStatus;
import com.Responder_Service.Enums.ResponderType;
import com.Responder_Service.FeignClient.IncidentServiceClient;
import com.Responder_Service.FeignClient.LocationServiceClient;
import com.Responder_Service.FeignClient.AuditServiceClient;
import com.Responder_Service.Model.Responder;
import com.Responder_Service.Repository.ResponderEventRepository;
import com.Responder_Service.Repository.ResponderRepository;
import com.Responder_Service.Service.ResponderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named = "PROXIMITY_TEST_POSTGRES", matches = "true")
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/ercp_proximitytest_responder",
        "spring.datasource.username=ercp_dev"
})
class ResponderAssignmentPostgresTest {
    @Autowired ResponderService service;
    @Autowired ResponderRepository responders;
    @Autowired ResponderEventRepository events;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean LocationServiceClient locations;
    @MockitoBean IncidentServiceClient incidents;
    @MockitoBean AuditServiceClient logs;

    @Test void claimsAreAtomicAndOneIncidentCannotGetTwoPrimaryAssignments() throws Exception {
        String namePrefix = "dispatch-test-" + UUID.randomUUID();
        int firstIncident = jdbc.queryForObject("SELECT 1 + CAST(random() * 1000000000 AS integer)", Integer.class);
        int otherIncident = firstIncident + 1;
        Responder far = available(namePrefix + "-far", 51);
        Responder near = available(namePrefix + "-near", 52);
        Responder spare = available(namePrefix + "-spare", 53);
        Responder busy = available(namePrefix + "-busy", 54);
        busy.setStatus(ResponderStatus.ON_SCENE);
        responders.save(busy);
        var rankStarted = new CountDownLatch(2);
        when(locations.findByIds(anySet())).thenAnswer(call -> {
            rankStarted.countDown();
            assertTrue(rankStarted.await(10, TimeUnit.SECONDS));
            return List.of(new LocationDTO(51, 0.0, 1.0, null), new LocationDTO(52, 0.0, 0.1, null),
                    new LocationDTO(53, 0.0, 2.0, null), new LocationDTO(54, 0.0, 0.0, null));
        });

        var executor = Executors.newFixedThreadPool(3);
        try {
            var first = executor.submit(() -> service.assignAppropriateResponder(incident(firstIncident)));
            var same = executor.submit(() -> service.assignAppropriateResponder(incident(firstIncident)));
            var other = executor.submit(() -> service.assignAppropriateResponder(incident(otherIncident)));
            first.get(15, TimeUnit.SECONDS);
            same.get(15, TimeUnit.SECONDS);
            other.get(15, TimeUnit.SECONDS);

            var firstAssigned = responders.findByIncidentId(firstIncident);
            var otherAssigned = responders.findByIncidentId(otherIncident);
            assertEquals(1, firstAssigned.size());
            assertEquals(1, otherAssigned.size());
            assertNotEquals(firstAssigned.get(0).getResponderId(), otherAssigned.get(0).getResponderId());
            assertEquals(ResponderStatus.AVAILABLE, responders.findById(spare.getResponderId()).orElseThrow().getStatus());
            assertEquals(ResponderStatus.ON_SCENE, responders.findById(busy.getResponderId()).orElseThrow().getStatus());
            assertEquals(1, events.findByResponderIdOrderByIdAsc(near.getResponderId()).size());
            assertEquals(1, events.findByResponderIdOrderByIdAsc(far.getResponderId()).size());

            service.updateStatus(firstAssigned.get(0).getResponderId(), ResponderStatus.AVAILABLE);
            service.assignAppropriateResponder(incident(firstIncident));
            assertTrue(responders.findByIncidentId(firstIncident).isEmpty());
        } finally {
            executor.shutdownNow();
            jdbc.update("DELETE FROM responder_events WHERE incident_id IN (?, ?)", firstIncident, otherIncident);
            jdbc.update("DELETE FROM responders WHERE name LIKE ?", namePrefix + "%");
        }
    }

    private Responder available(String name, int locationId) {
        Responder responder = new Responder();
        responder.setName(name);
        responder.setType(ResponderType.FIREFIGHTER);
        responder.setStatus(ResponderStatus.AVAILABLE);
        responder.setLocationId(locationId);
        return responders.save(responder);
    }

    private static IncidentDTO incident(int id) {
        IncidentDTO incident = new IncidentDTO();
        incident.setIncidentId(id);
        incident.setStatus(IncidentStatus.NEW);
        incident.setType(IncidentType.FIRE);
        incident.setIncidentLocation(new LocationDTO(77, 0.0, 0.0, null));
        return incident;
    }
}
