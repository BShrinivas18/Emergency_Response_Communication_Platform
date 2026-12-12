package com.Responder_Service;

import com.Responder_Service.DTO.IncidentDTO;
import com.Responder_Service.DTO.LocationDTO;
import com.Responder_Service.Enums.IncidentStatus;
import com.Responder_Service.Enums.IncidentType;
import com.Responder_Service.Enums.ResponderType;
import com.Responder_Service.FeignClient.IncidentServiceClient;
import com.Responder_Service.FeignClient.LocationServiceClient;
import com.Responder_Service.FeignClient.AuditServiceClient;
import com.Responder_Service.Repository.ResponderEventRepository;
import com.Responder_Service.Repository.ResponderRepository;
import com.Responder_Service.Repository.ResponderRepository.AssignmentCandidate;
import com.Responder_Service.Service.ResponderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

import static com.Responder_Service.Enums.ResponderStatus.ASSIGNED;
import static com.Responder_Service.Enums.ResponderStatus.AVAILABLE;
import static com.Responder_Service.Enums.ResponderType.FIREFIGHTER;
import static com.Responder_Service.Enums.ResponderType.POLICE_OFFICER;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ResponderAssignmentTest {
    @Mock ResponderRepository responders;
    @Mock ResponderEventRepository events;
    @Mock LocationServiceClient locations;
    @Mock IncidentServiceClient incidents;
    @Mock AuditServiceClient logs;
    @Mock JdbcTemplate jdbc;
    @InjectMocks ResponderService service;

    @Test void prefersTheClosestSpecialistAcrossTheAntimeridianInOneLookup() {
        IncidentDTO incident = activeIncident();
        incident.setIncidentLocation(new LocationDTO(90, 0.0, 179.9, null));
        when(responders.findByStatusAndIncidentIdIsNullAndTypeIn(AVAILABLE, Set.of(FIREFIGHTER, POLICE_OFFICER)))
                .thenReturn(List.of(new Candidate(1, null, FIREFIGHTER), new Candidate(2, 12, FIREFIGHTER),
                        new Candidate(3, 13, FIREFIGHTER), new Candidate(4, 14, POLICE_OFFICER)));
        when(locations.findByIds(Set.of(12, 13, 14))).thenReturn(List.of(
                new LocationDTO(12, 0.0, 179.0, null), new LocationDTO(13, 0.0, -179.95, null),
                new LocationDTO(14, 0.0, 179.9, null)));
        when(responders.claim(eq(3), eq(42), any(), eq(ASSIGNED), eq(AVAILABLE), eq(FIREFIGHTER), eq(13)))
                .thenReturn(1);

        service.assignAppropriateResponder(incident);

        verify(locations).findByIds(Set.of(12, 13, 14));
        verifyNoMoreInteractions(locations);
        verify(responders, times(1)).claim(anyInt(), eq(42), any(), eq(ASSIGNED), eq(AVAILABLE), any(), anyInt());
        verify(events).save(argThat(event -> event.getResponderId() == 3 && event.getEventType().equals("ASSIGNED")));
    }

    @Test void triesPoliceFallbackWhenTheSpecialistWasJustClaimed() {
        IncidentDTO incident = activeIncident();
        incident.setLocationId(90);
        when(responders.findByStatusAndIncidentIdIsNullAndTypeIn(AVAILABLE, Set.of(FIREFIGHTER, POLICE_OFFICER)))
                .thenReturn(List.of(new Candidate(1, null, POLICE_OFFICER), new Candidate(2, 12, FIREFIGHTER)));
        when(locations.findByIds(Set.of(90, 12))).thenThrow(new IllegalStateException("Location Service unavailable"));
        when(responders.claim(eq(2), eq(42), any(), eq(ASSIGNED), eq(AVAILABLE), eq(FIREFIGHTER), eq(12)))
                .thenReturn(0);
        when(responders.claim(eq(1), eq(42), any(), eq(ASSIGNED), eq(AVAILABLE), eq(POLICE_OFFICER), eq(0)))
                .thenReturn(1);

        service.assignAppropriateResponder(incident);

        var order = inOrder(responders, events);
        order.verify(responders).claim(eq(2), eq(42), any(), eq(ASSIGNED), eq(AVAILABLE), eq(FIREFIGHTER), eq(12));
        order.verify(responders).claim(eq(1), eq(42), any(), eq(ASSIGNED), eq(AVAILABLE), eq(POLICE_OFFICER), eq(0));
        order.verify(events).save(argThat(event -> event.getResponderId() == 1));
    }

    @Test void additionalAssignmentUsesTheIncidentLocationInTheSameBatchAndSurvivesLogFailure() {
        IncidentDTO incident = activeIncident();
        incident.setLocationId(90);
        when(incidents.getDispatchContext(42)).thenReturn(incident);
        when(responders.findByStatusAndIncidentIdIsNullAndTypeIn(AVAILABLE, Set.of(FIREFIGHTER)))
                .thenReturn(List.of(new Candidate(2, 12, FIREFIGHTER), new Candidate(3, 13, FIREFIGHTER)));
        when(locations.findByIds(Set.of(90, 12, 13))).thenReturn(List.of(
                new LocationDTO(90, 0.0, 0.0, null), new LocationDTO(12, 1.0, 0.0, null),
                new LocationDTO(13, 0.0, 0.01, null)));
        when(responders.claim(eq(3), eq(42), any(), eq(ASSIGNED), eq(AVAILABLE), eq(FIREFIGHTER), eq(13)))
                .thenReturn(1);
        doThrow(new IllegalStateException("Log Service unavailable")).when(logs).createLog(any());

        assertTrue(service.requestAdditionalResponders(42, FIREFIGHTER));
        verify(events).save(argThat(event -> event.getResponderId() == 3
                && event.getEventType().equals("ADDITIONAL_ASSIGNMENT")));
    }

    @Test void reportsWhenTheRequestedTypeIsUnavailableWithoutBroaderFallback() {
        IncidentDTO incident = activeIncident();
        incident.setLocationId(90);
        when(incidents.getDispatchContext(42)).thenReturn(incident);
        when(responders.findByStatusAndIncidentIdIsNullAndTypeIn(AVAILABLE, Set.of(FIREFIGHTER))).thenReturn(List.of());

        assertFalse(service.requestAdditionalResponders(42, FIREFIGHTER));
        verifyNoInteractions(locations, events);
    }

    @Test void writtenAddressWithoutPositionCannotAssignEvenWhenRespondersAreAvailable() {
        var incident = activeIncident();
        when(incidents.getDispatchContext(42)).thenReturn(incident);
        service.assignAppropriateResponder(incident);
        assertEquals(422, assertThrows(ResponseStatusException.class,
                () -> service.requestAdditionalResponders(42, FIREFIGHTER)).getStatusCode().value());
        verifyNoInteractions(responders, events, locations, logs, jdbc);
    }

    @Test void simulatorAndClosedReportsCannotAssignPlatformResponders() {
        IncidentDTO incident = activeIncident();
        incident.setLocationId(90);
        incident.setSimulatorReport(true);
        when(incidents.getDispatchContext(42)).thenReturn(incident);
        service.assignAppropriateResponder(incident);
        assertEquals(422, assertThrows(ResponseStatusException.class,
                () -> service.requestAdditionalResponders(42, FIREFIGHTER)).getStatusCode().value());

        incident.setSimulatorReport(false);
        incident.setStatus(IncidentStatus.CLOSED);
        assertEquals(422, assertThrows(ResponseStatusException.class,
                () -> service.requestAdditionalResponders(42, FIREFIGHTER)).getStatusCode().value());
        verifyNoInteractions(responders, events, locations, logs, jdbc);
    }

    private static IncidentDTO activeIncident() {
        IncidentDTO incident = new IncidentDTO();
        incident.setIncidentId(42);
        incident.setType(IncidentType.FIRE);
        incident.setStatus(IncidentStatus.NEW);
        return incident;
    }

    private record Candidate(int id, Integer locationId, ResponderType type) implements AssignmentCandidate {
        @Override public int getResponderId() { return id; }
        @Override public Integer getLocationId() { return locationId; }
        @Override public ResponderType getType() { return type; }
    }
}
