package com.Responder_Service;

import com.Responder_Service.DTO.IncidentDTO;
import com.Responder_Service.DTO.LocationDTO;
import com.Responder_Service.Enums.*;
import com.Responder_Service.FeignClient.*;
import com.Responder_Service.Model.Responder;
import com.Responder_Service.Repository.ResponderRepository;
import com.Responder_Service.Service.DispatchService;
import com.Responder_Service.Service.DispatchService.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named="PROXIMITY_TEST_POSTGRES",matches="true")
@SpringBootTest(properties={"eureka.client.enabled=false","spring.datasource.url=jdbc:postgresql://127.0.0.1:55432/ercp_proximitytest_responder","spring.datasource.username=ercp_dev","ercp.spatial.enabled=false"})
class DispatchWorkflowPostgresTest {
    @Autowired DispatchService dispatch;
    @Autowired ResponderRepository crews;
    @Autowired JdbcTemplate db;
    @MockitoBean LocationServiceClient locations;
    @MockitoBean IncidentServiceClient incidents;
    @MockitoBean AuditServiceClient logs;
    final List<Integer> cases=new ArrayList<>(), responders=new ArrayList<>();
    final int base=ThreadLocalRandom.current().nextInt(100000000,900000000);

    @BeforeEach void distances() {
        when(locations.findByIds(anySet())).thenReturn(List.of(
                new LocationDTO(71,12.0,77.0,null), new LocationDTO(72,12.01,77.0,null),
                new LocationDTO(73,12.02,77.0,null), new LocationDTO(74,12.03,77.0,null)));
    }

    int receive() {
        int id=base+cases.size();
        cases.add(id);
        var report=new IncidentDTO();
        report.setIncidentId(id); report.setType(IncidentType.FIRE);
        report.setLocationId(71); report.setStatus(IncidentStatus.NEW);
        dispatch.receive(report);
        assertEquals("TRIAGE_PENDING",dispatch.detail(id).incident().stage());
        return id;
    }

    int crew(int point,LocalDate expiry,LocalDateTime seen) {
        var r=new Responder();
        r.setName("fixture-"+UUID.randomUUID()); r.setType(ResponderType.FIREFIGHTER);
        r.setStatus(ResponderStatus.AVAILABLE); r.setLocationId(point);
        r.setQualifiedUntil(expiry); r.setPositionConfirmedAt(seen);
        int id=crews.save(r).getResponderId();
        responders.add(id);
        return id;
    }

    void command(int id,String action,int count) {
        dispatch.command(id,new Command(action,"FIREFIGHTER","URGENT",count,"Dispatch drill",null,
                dispatch.detail(id).incident().revision()),"dispatcher");
    }
    Slot slot(int id) { return dispatch.detail(id).slots().getFirst(); }
    void respond(Slot slot,String action) {
        dispatch.reply(slot.responderId(),slot.id(),new Reply(action,slot.version(),"Training drill"),"fixture-unit");
    }

    @Test void declineAndExpiryReleaseAndExcludeThePreviousUnit() {
        var valid=LocalDate.now().plusDays(1);
        var now=LocalDateTime.now();
        crew(71,valid.minusDays(2),now);
        crew(71,valid,now.minusDays(1));
        int near=crew(72,valid,now), next=crew(73,valid,now), last=crew(74,valid,now);
        int id=receive();
        command(id,"TRIAGE",1);
        var first=slot(id);
        assertEquals(near,first.responderId()); assertEquals("ASSIGNMENT_OFFERED",dispatch.detail(id).incident().stage());
        respond(first,"DECLINE");
        var second=slot(id);
        assertEquals(next,second.responderId());
        assertNull(crews.findById(near).orElseThrow().getIncidentId());
        assertThrows(ResponseStatusException.class,()->respond(first,"ACCEPT"));
        db.update("update dispatch_slots set expires_at=now()-interval '1 second' where id=?",first.id());
        assertThrows(ResponseStatusException.class,()->respond(second,"ACCEPT"));
        dispatch.tick(id);
        assertEquals(last,slot(id).responderId());
        respond(slot(id),"ACCEPT"); respond(slot(id),"EN_ROUTE"); respond(slot(id),"ON_SCENE");
        command(id,"RESOLVE",0); command(id,"CLOSE",0);
        var detail=dispatch.detail(id);
        assertEquals("CLOSED",detail.incident().stage());
        assertNull(crews.findById(last).orElseThrow().getIncidentId());
        var states=detail.events().stream().map(e->e.get("state")).toList();
        assertTrue(states.containsAll(List.of("RECEIVED","AWAITING_DISPATCH","DECLINED","TIMED_OUT","DISPATCHED","EN_ROUTE","ON_SCENE","RESOLVED","CLOSED")));
        for(var e:detail.events()) for(String field:List.of("actor","origin","reason","correlation_id","occurred_at")) assertNotNull(e.get(field));
    }

    @Test void concurrentRequestsOnlyReserveOneExclusiveResponderAndLeaveOtherSlotsWaiting() throws Exception {
        int who=crew(72,LocalDate.now().plusDays(1),LocalDateTime.now());
        int a=receive(),b=receive();
        var start=new CountDownLatch(1);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Void>> requests=new ArrayList<>();
            for(int id:List.of(a,b)) requests.add(executor.submit(()->{start.await();command(id,"TRIAGE",2);return null;}));
            start.countDown();
            for(var request:requests) request.get(20,TimeUnit.SECONDS);
        }
        var slots=new ArrayList<>(dispatch.detail(a).slots()); slots.addAll(dispatch.detail(b).slots());
        assertEquals(4,slots.size());
        assertEquals(1,slots.stream().filter(s->Objects.equals(s.responderId(),who) && s.state().equals("OFFERED")).count());
        assertEquals(3,slots.stream().filter(s->s.state().equals("WAITING")).count());
        int assigned=dispatch.offers(who).getFirst().incidentId();
        int waiting=assigned==a?b:a;
        dispatch.command(waiting,new Command("DUPLICATE",null,null,null,"Same training incident",assigned,dispatch.detail(waiting).incident().revision()),"dispatcher");
        assertEquals(assigned,dispatch.detail(waiting).incident().duplicateOf());
        command(assigned,"CANCEL",0);
        assertTrue(dispatch.offers(who).isEmpty());
        command(waiting,"RETRY",0);
        assertEquals(waiting,dispatch.offers(who).getFirst().incidentId());
    }

    @AfterEach void cleanup() {
        for(int id:cases) {
            db.update("delete from dispatch_events where incident_id=?",id);
            db.update("delete from dispatch_attempts where slot_id in(select id from dispatch_slots where incident_id=?)",id);
            db.update("delete from dispatch_slots where incident_id=?",id);
            db.update("update dispatch_cases set duplicate_of=null where duplicate_of=?",id);
            db.update("delete from dispatch_cases where incident_id=?",id);
        }
        for(int id:responders) crews.deleteById(id);
    }
}
