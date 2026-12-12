package com.Responder_Service.Service;

import com.Responder_Service.DTO.IncidentDTO;
import com.Responder_Service.Enums.*;
import com.Responder_Service.Repository.ResponderRepository;
import com.Responder_Service.Repository.ResponderRepository.AssignmentCandidate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

@Service
public class DispatchService {
    public record Case(int incidentId, String stage, String capability, String priority, int locationId, Integer duplicateOf, long revision) {}
    public record Slot(long id, int incidentId, String capability, String state, Integer responderId, long version, Instant expiresAt) {}
    public record Audit(String actor, String origin, String reason, UUID correlationId) {
        static Audit system(String reason) { return new Audit("SYSTEM","DISPATCH",reason,UUID.randomUUID()); }
        Audit withDetail(String detail) { return new Audit(actor,origin,detail + ". " + reason,correlationId); }
    }
    public record Command(String action, String capability, String priority, Integer count, String reason, Integer originalId, Long revision) {}
    public record Reply(String action, long version, String reason) {}
    public record Detail(Case incident, List<Slot> slots, List<Map<String,Object>> events) {}
    private static final Set<String> TERMINAL = Set.of("RESOLVED","CLOSED","CANCELLED");
    private final JdbcTemplate db;
    private final ResponderRepository responders;
    private final ResponderService proximity;
    private final int offerSeconds;
    private final int freshHours;

    public DispatchService(JdbcTemplate db, ResponderRepository responders, ResponderService proximity,
            @Value("${ercp.offer-seconds:120}") int offerSeconds,
            @Value("${ercp.position-fresh-hours:12}") int freshHours) {
        this.db=db; this.responders=responders; this.proximity=proximity;
        this.offerSeconds=Math.max(5,offerSeconds); this.freshHours=Math.max(1,freshHours);
    }

    private static ResponseStatusException conflict(String msg) { return new ResponseStatusException(HttpStatus.CONFLICT,msg); }
    private static ResponseStatusException bad(String msg) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,msg); }
    private static String note(String value) {
        if(value==null || value.isBlank() || value.length()>500) throw bad("Enter a reason of up to 500 characters");
        return value.strip();
    }
    private Case row(java.sql.ResultSet r,int n) throws java.sql.SQLException {
        return new Case(r.getInt("incident_id"),r.getString("stage"),r.getString("capability"),r.getString("priority"),
                r.getInt("location_id"),r.getObject("duplicate_of",Integer.class),r.getLong("revision"));
    }
    private Slot slot(java.sql.ResultSet r,int n) throws java.sql.SQLException {
        var expiry=r.getTimestamp("expires_at");
        return new Slot(r.getLong("id"),r.getInt("incident_id"),r.getString("capability"),r.getString("state"),
                r.getObject("responder_id",Integer.class),r.getLong("version"),expiry==null?null:expiry.toInstant());
    }
    private Case load(int id, boolean lock) {
        return db.query("select * from dispatch_cases where incident_id=?"+(lock?" for update":""),this::row,id)
            .stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Unknown dispatch case"));
    }
    private void event(int id, Long slot, Integer person, String from,String to,Audit a) {
        db.update("insert into dispatch_events(incident_id,slot_id,responder_id,previous_state,state,actor,origin,reason,correlation_id) values(?,?,?,?,?,?,?,?,?)",
                id,slot,person,from,to,a.actor(),a.origin(),a.reason(),a.correlationId());
        db.update("update dispatch_cases set revision=revision+1 where incident_id=?",id);
    }
    private void stage(Case c,String next,Audit a) {
        if(next.equals(c.stage())) return;
        db.update("update dispatch_cases set stage=? where incident_id=?",next,c.incidentId());
        event(c.incidentId(),null,null,c.stage(),next,a);
    }

    @Transactional
    public void receive(IncidentDTO incident) {
        if(incident==null || incident.getIncidentId()<=0 || incident.isSimulatorReport() || incident.getType()==null) return;
        int id=incident.getIncidentId();
        String capability=ResponderService.getRequiredResponderType(incident.getType()).name();
        int created=db.update("insert into dispatch_cases(incident_id,incident_type,location_id,stage,capability) values(?,?,?,'RECEIVED',?) on conflict do nothing",
                id,incident.getType().name(),incident.getLocationId(),capability);
        Case c=load(id,true);
        Audit a=Audit.system("Incident intake");
        if(created==1) {
            event(id,null,null,null,"RECEIVED",a);
            String initial=switch(incident.getStatus()) {
                case RESOLVED -> "RESOLVED"; case CLOSED -> "CLOSED";
                default -> "TRIAGE_PENDING";
            };
            stage(c,initial,a);
            if (!TERMINAL.contains(initial)) {
                for (var r : responders.findByIncidentId(id)) {
                    String state = switch (r.getStatus()) {
                        case ASSIGNED -> "ACCEPTED";
                        case ON_ROUTE -> "EN_ROUTE";
                        case REACHED_LOCATION, ON_SCENE -> "ON_SCENE";
                        default -> "";
                    };
                    if (state.isEmpty() || r.getType() == null) continue;
                    long slot = db.queryForObject("insert into dispatch_slots(incident_id,capability,state,responder_id,next_attempt) values(?,?,?,?,null) returning id",
                            Long.class,id,r.getType().name(),state,r.getResponderId());
                    event(id,slot,r.getResponderId(),null,state,Audit.system("Imported existing responder assignment"));
                }
                aggregate(id,a);
            }
        } else if(c.locationId()==0 && incident.getLocationId()>0) {
            db.update("update dispatch_cases set location_id=? where incident_id=?",incident.getLocationId(),id);
            event(id,null,null,c.stage(),"LOCATION_CONFIRMED",Audit.system("Confirmed reporting location"));
        }
    }

    public List<Map<String,Object>> alerts() {
        return db.queryForList("select e.incident_id,e.state,e.reason,e.occurred_at from dispatch_events e join dispatch_cases c using(incident_id) where e.state in ('DECLINED','TIMED_OUT','REVIEW_REQUIRED') and c.stage not in ('CANCELLED','CLOSED','RESOLVED') order by e.id desc limit 12");
    }
    public List<Case> cases() { return db.query("select * from dispatch_cases order by incident_id desc",this::row); }
    public Detail detail(int id) {
        return new Detail(load(id,false),db.query("select * from dispatch_slots where incident_id=? order by id",this::slot,id),
            db.queryForList("select previous_state,state,actor,origin,reason,correlation_id,occurred_at,responder_id from dispatch_events where incident_id=? order by id desc",id));
    }
    public List<Map<String,Object>> activity(int id) {
        return db.queryForList("select incident_id,state,actor,origin,reason,occurred_at,correlation_id from dispatch_events where responder_id=? order by id desc limit 100",id);
    }
    public List<Slot> offers(int responderId) {
        return db.query("select * from dispatch_slots where responder_id=? and state in ('OFFERED','ACCEPTED','EN_ROUTE','ON_SCENE') order by id",this::slot,responderId);
    }
    public boolean managed(int responderId) { return !offers(responderId).isEmpty(); }

    @Transactional
    public void command(int id,Command cmd,String actor) {
        if(cmd==null || cmd.action()==null || cmd.revision()==null) throw bad("Action and case revision required");
        if("DUPLICATE".equals(cmd.action())) db.query("select pg_advisory_xact_lock(173801, 0)",rs->{});
        Case c=load(id,true);
        if(c.revision()!=cmd.revision()) throw conflict("Case changed. Refresh and review it again.");
        Audit a=new Audit(actor,"DISPATCHER",note(cmd.reason()),UUID.randomUUID());
        switch(cmd.action()) {
            case "TRIAGE","ADD" -> {
                boolean first=cmd.action().equals("TRIAGE");
                if(first!=c.stage().equals("TRIAGE_PENDING") || TERMINAL.contains(c.stage()))
                    throw conflict("Resources cannot be requested at this stage");
                if(c.locationId()<=0) throw conflict("Confirm the incident location first");
                ResponderType required;
                try { required=ResponderType.valueOf(cmd.capability()); } catch(RuntimeException e){throw bad("Select a qualification");}
                if(!Set.of("STANDARD","URGENT","CRITICAL").contains(Objects.toString(cmd.priority(),""))) throw bad("Select a priority");
                int count=cmd.count()==null?1:cmd.count();
                if(count<1 || count>10) throw bad("Request 1 to 10 qualified resources at a time");
                if(first) {
                    db.update("update dispatch_cases set capability=?, priority=? where incident_id=?",required.name(),cmd.priority(),id);
                    stage(c,"AWAITING_DISPATCH",a);
                }
                for(int i=0;i<count;i++){
                    long slot=db.queryForObject("insert into dispatch_slots(incident_id,capability) values(?,?) returning id",Long.class,id,required.name());
                    event(id,slot,null,null,"RESOURCE_REQUESTED",a.withDetail(required.name()+" requested at "+cmd.priority()+" priority"));
                }
                allocate(id,a);
            }
            case "RETRY" -> {
                if(TERMINAL.contains(c.stage())) throw conflict("Case is terminal");
                event(id,null,null,c.stage(),"RETRY_REQUESTED",a);
                db.update("update dispatch_slots set next_attempt=now() where incident_id=? and state='WAITING'",id);
                allocate(id,a);
            }
            case "DUPLICATE" -> {
                if(cmd.originalId()==null || cmd.originalId()==id || c.duplicateOf()!=null || TERMINAL.contains(c.stage())) throw bad("Choose another original incident");
                Case original=load(cmd.originalId(),true);
                if(original.duplicateOf()!=null || db.queryForObject("select count(*) from dispatch_cases where duplicate_of=?",Integer.class,id)>0)
                    throw conflict("Choose the original incident directly");
                db.update("update dispatch_cases set duplicate_of=? where incident_id=?",cmd.originalId(),id);
                event(id,null,null,c.stage(),"DUPLICATE_LINKED",a.withDetail("Linked to incident #"+cmd.originalId()));
            }
            case "CANCEL","RESOLVE","CLOSE" -> {
                String next=switch(cmd.action()){case "CLOSE"->"CLOSED";case "RESOLVE"->"RESOLVED";default->"CANCELLED";};
                if(cmd.action().equals("CLOSE") ? !c.stage().equals("RESOLVED") :
                    TERMINAL.contains(c.stage()) || (cmd.action().equals("RESOLVE") && !c.stage().equals("ON_SCENE")))
                    throw conflict("Invalid incident transition");
                for(Slot s:db.query("select * from dispatch_slots where incident_id=? and state not in ('DONE','CANCELLED') order by responder_id",this::slot,id)) {
                    release(s); String end=next.equals("CANCELLED")?"CANCELLED":"DONE";
                    db.update("update dispatch_slots set state=?, version=version+1, expires_at=null,next_attempt=null where id=?",end,s.id());
                    event(id,s.id(),s.responderId(),s.state(),end,a);
                }
                stage(c,next,a);
            }
            default -> throw bad("Unknown dispatch action");
        }
    }

    private void release(Slot s) {
        if(s.responderId()!=null) db.update("update responders set incident_id=null,status=?,last_update=localtimestamp where responder_id=? and incident_id=?",
                ResponderStatus.AVAILABLE.ordinal(),s.responderId(),s.incidentId());
    }
    private void requeue(Slot s,String outcome,Audit a) {
        release(s);
        db.update("update dispatch_slots set state='WAITING',responder_id=null,expires_at=null,next_attempt=now(),version=version+1 where id=?",s.id());
        event(s.incidentId(),s.id(),s.responderId(),s.state(),outcome,a);
    }
    private void allocate(int id,Audit a) {
        Case c=load(id,false);
        if(c.locationId()<=0 || TERMINAL.contains(c.stage())) return;
        for(Slot s:db.query("select * from dispatch_slots where incident_id=? and state='WAITING' and next_attempt<=now() order by id",this::slot,id)) {
            offer(c,s,a);
        }
        aggregate(id,a);
    }
    private void offer(Case c,Slot s,Audit a) {
        ResponderType type=ResponderType.valueOf(s.capability());
        var available=responders.findByStatusAndIncidentIdIsNullAndTypeIn(ResponderStatus.AVAILABLE,Set.of(type));
        var source=new IncidentDTO(); source.setLocationId(c.locationId());
        var scores=proximity.proximityScores(source,available);
        var candidates=available.stream().filter(r->r.getLocationId()!=null && scores.containsKey(r.getLocationId()))
                .sorted(Comparator.comparingDouble((AssignmentCandidate r)->scores.get(r.getLocationId())).thenComparingInt(AssignmentCandidate::getResponderId)).toList();
        for(var r:candidates) {
            int who=r.getResponderId();
            int reserved=db.update("""
                update responders set incident_id=?,last_update=localtimestamp
                where responder_id=? and incident_id is null and status=? and type=? and location_id=?
                  and coalesce(archived,false)=false and qualified_until>=current_date
                  and position_confirmed_at >= localtimestamp - (? * interval '1 hour')
                  and not exists(select 1 from dispatch_attempts where slot_id=? and responder_id=?)
                """,c.incidentId(),who,ResponderStatus.AVAILABLE.ordinal(),type.ordinal(),r.getLocationId(),freshHours,s.id(),who);
            if(reserved==0) continue;
            db.update("insert into dispatch_attempts values(?,?)",s.id(),who);
            db.update("update dispatch_slots set state='OFFERED',responder_id=?,version=version+1,expires_at=clock_timestamp()+(? * interval '1 second'),next_attempt=null where id=?",who,offerSeconds,s.id());
            event(c.incidentId(),s.id(),who,"WAITING","OFFERED",a.withDetail("Nearest eligible "+s.capability()+" selected"));
            return;
        }
        db.update("update dispatch_slots set next_attempt=now()+interval '30 seconds' where id=?",s.id());
        if(!Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from dispatch_events where slot_id=? and state='REVIEW_REQUIRED')",Boolean.class,s.id())))
            event(c.incidentId(),s.id(),null,"WAITING","REVIEW_REQUIRED",Audit.system("No untried, qualified and available responder with a current position"));
    }
    private void aggregate(int id,Audit a) {
        Case c=load(id,false);
        List<String> states=db.queryForList("select state from dispatch_slots where incident_id=?",String.class,id);
        if(states.isEmpty() || TERMINAL.contains(c.stage())) return;
        String next=states.contains("ON_SCENE")?"ON_SCENE":states.contains("EN_ROUTE")?"EN_ROUTE":
            states.contains("ACCEPTED")?"DISPATCHED":states.contains("OFFERED")?"ASSIGNMENT_OFFERED":"AWAITING_DISPATCH";
        stage(c,next,a);
    }

    @Transactional
    public void reply(int who,long slotId,Reply reply,String actor) {
        if(reply==null || reply.action()==null) throw bad("Offer action required");
        List<Integer> ids=db.queryForList("select incident_id from dispatch_slots where id=?",Integer.class,slotId);
        if(ids.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Case c=load(ids.getFirst(),true);
        Slot s=db.queryForObject("select * from dispatch_slots where id=?",this::slot,slotId);
        if(!Objects.equals(s.responderId(),who) || s.version()!=reply.version() || TERMINAL.contains(c.stage())) throw conflict("Offer is no longer current");
        String action=reply.action();
        Audit a=new Audit(actor,"RESPONDER",action.equals("DECLINE")?note(reply.reason()):action,UUID.randomUUID());
        if(s.state().equals("OFFERED") && !Boolean.TRUE.equals(db.queryForObject("select expires_at>clock_timestamp() from dispatch_slots where id=?",Boolean.class,slotId)))
            throw conflict("Offer expired");
        if(action.equals("DECLINE") && s.state().equals("OFFERED")) { requeue(s,"DECLINED",a); allocate(c.incidentId(),a); return; }
        String next; ResponderStatus status;
        if(action.equals("ACCEPT") && s.state().equals("OFFERED")) {next="ACCEPTED";status=ResponderStatus.ASSIGNED;}
        else if(action.equals("EN_ROUTE") && s.state().equals("ACCEPTED")) {next="EN_ROUTE";status=ResponderStatus.ON_ROUTE;}
        else if(action.equals("ON_SCENE") && s.state().equals("EN_ROUTE")) {next="ON_SCENE";status=ResponderStatus.ON_SCENE;}
        else throw conflict("Invalid offer transition");
        if(db.update("update responders set status=?,last_update=localtimestamp where responder_id=? and incident_id=?",status.ordinal(),who,c.incidentId())!=1)
            throw conflict("Responder assignment changed");
        db.update("update dispatch_slots set state=?, expires_at=null, version=version+1 where id=?",next,slotId);
        event(c.incidentId(),slotId,who,s.state(),next,a);
        aggregate(c.incidentId(),a);
    }
    public List<Integer> due() {
        return db.queryForList("select distinct incident_id from dispatch_slots where (state='OFFERED' and expires_at<=now()) or (state='WAITING' and next_attempt<=now()) order by incident_id limit 100",Integer.class);
    }
    @Transactional
    public void tick(int id) {
        load(id,true);
        Audit a=Audit.system("Acknowledgement deadline elapsed");
        for(Slot s:db.query("select * from dispatch_slots where incident_id=? and state='OFFERED' and expires_at<=now()",this::slot,id)) requeue(s,"TIMED_OUT",a);
        allocate(id,Audit.system("Scheduled dispatch review"));
    }
}
