package com.Incident_Service.Service;

import com.Incident_Service.Dto.DispatchContext;
import com.Incident_Service.Dto.LocationDTO;
import com.Incident_Service.Dto.VictimDTO;
import com.Incident_Service.FeignClient.ResponderServiceClient;
import com.Incident_Service.FeignClient.VictimServiceClient;
import com.Incident_Service.Model.Incident;
import com.Incident_Service.Repository.IncidentRepository;
import org.ercp.hosted.HostedActivityWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class IntakeDelivery {
    public enum Kind {
        DISPATCH("dispatch_synced IS NOT TRUE AND (dispatch_due IS NULL OR dispatch_due <= now())"),
        LOCATION("location_due <= now() AND location_id = 0"),
        CONTACT("contact_due <= now() AND (contact_latitude IS NOT NULL OR reported_latitude IS NULL OR location_id > 0)");

        final String eligible;
        final String due;
        final String attempts;
        Kind(String eligible) {
            this.eligible = eligible;
            String prefix = name().toLowerCase(Locale.ROOT);
            this.due = prefix + "_due";
            this.attempts = prefix + "_attempts";
        }
    }

    private record Claim(int id, int attempt) {}
    private static final Logger log = LoggerFactory.getLogger(IntakeDelivery.class);
    private final JdbcTemplate db;
    private final IncidentRepository incidents;
    private final IncidentService service;
    private final ResponderServiceClient responders;
    private final VictimServiceClient victims;
    private final HostedActivityWindow activity;

    public IntakeDelivery(JdbcTemplate db, IncidentRepository incidents, IncidentService service,
                          ResponderServiceClient responders, VictimServiceClient victims, ObjectProvider<HostedActivityWindow> activity) {
        this.db = db;
        this.incidents = incidents;
        this.service = service;
        this.responders = responders;
        this.victims = victims;
        this.activity = activity.getIfAvailable();
    }

    @Scheduled(fixedDelayString="${ercp.intake-sync-ms:5000}", initialDelayString="${ercp.intake-initial-ms:5000}")
    public void dispatch() { run(Kind.DISPATCH); }
    @Scheduled(fixedDelayString="${ercp.intake-sync-ms:5000}", initialDelayString="${ercp.intake-initial-ms:5000}")
    public void locate() { run(Kind.LOCATION); }
    @Scheduled(fixedDelayString="${ercp.intake-sync-ms:5000}", initialDelayString="${ercp.intake-initial-ms:5000}")
    public void contact() { run(Kind.CONTACT); }

    private void run(Kind kind) {
        if (activity != null && !activity.active()) return;
        for (int count = 0; count < 10; count++) {
            if (!deliverNext(kind)) break;
        }
    }

    public boolean deliverNext(Kind kind) {
        // Each SQL statement commits independently. No connection stays checked out during HTTP.
        var claims = db.query("""
                WITH candidate AS (
                    SELECT incident_id FROM incidents WHERE erss_request_id IS NULL AND %s
                    ORDER BY %s NULLS FIRST, incident_id LIMIT 1 FOR UPDATE SKIP LOCKED
                ) UPDATE incidents i SET %s = now() + interval '90 seconds', %s = coalesce(%s, 0) + 1
                  FROM candidate c WHERE i.incident_id = c.incident_id RETURNING i.incident_id, i.%s
                """.formatted(kind.eligible, kind.due, kind.due, kind.attempts, kind.attempts, kind.attempts),
                (rs, n) -> new Claim(rs.getInt(1), rs.getInt(2)));
        if (claims.isEmpty()) return false;
        Claim claim = claims.getFirst();
        try {
            var incident = incidents.findById(claim.id());
            if (incident.isPresent()) deliver(kind, claim, incident.get());
        } catch (RuntimeException e) {
            int seconds = Math.min(300, 2 << Math.min(8, claim.attempt() - 1));
            db.update("UPDATE incidents SET " + kind.due + " = now() + ? * interval '1 second' WHERE incident_id = ? AND "
                    + kind.attempts + " = ? AND " + kind.due + " IS NOT NULL", seconds, claim.id(), claim.attempt());
            log.warn("{} delivery pending for incident {} after attempt {}", kind, claim.id(), claim.attempt());
        }
        return true;
    }

    private void deliver(Kind kind, Claim claim, Incident i) {
        switch (kind) {
            case DISPATCH -> {
                responders.assignResponder(new DispatchContext(i, IntakeStore.reportedPoint(i)));
                db.update("""
                        UPDATE incidents SET dispatch_synced=true, dispatch_due=null
                        WHERE incident_id=? AND dispatch_attempts=? AND location_id=?
                        """, claim.id(), claim.attempt(), i.getLocationId());
            }
            case LOCATION -> {
                int id = service.determineLocation(IntakeStore.reportedPoint(i)).getLocationId();
                if (id <= 0) throw new IllegalStateException("Missing location reference");
                db.update("""
                        UPDATE incidents SET location_id=?, location_due=null, dispatch_synced=false, dispatch_due=null
                        WHERE incident_id=? AND location_attempts=? AND location_id=0
                        """, id, claim.id(), claim.attempt());
            }
            case CONTACT -> {
                VictimDTO contact = new VictimDTO();
                contact.setName(i.getPendingName());
                contact.setContactInfo(i.getPendingContact());
                int place = i.getLocationId();
                if (i.getContactLatitude() != null) {
                    place = service.determineLocation(new LocationDTO(0, i.getContactLatitude(), i.getContactLongitude(),
                            i.getContactAddress())).getLocationId();
                    if (place <= 0) throw new IllegalStateException("Missing contact location reference");
                }
                contact.setLocationId(place > 0 ? place : null);
                Integer id = victims.attachContact(claim.id(), contact);
                if (id == null || id <= 0) throw new IllegalStateException("Missing contact reference");
                db.update("""
                        UPDATE incidents SET victim_id=?, contact_due=null, pending_name=null, pending_contact=null,
                            contact_latitude=null, contact_longitude=null, contact_address=null
                        WHERE incident_id=? AND contact_attempts=?
                        """, id, claim.id(), claim.attempt());
            }
        }
    }
}
