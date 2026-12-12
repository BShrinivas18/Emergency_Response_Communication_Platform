package com.Responder_Service.Service;

import com.Responder_Service.FeignClient.AuditServiceClient;
import org.ercp.audit.AuditPoint;
import org.ercp.audit.AuditPublisher;
import org.ercp.hosted.HostedActivityWindow;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class DispatchAuditPublisher extends AuditPublisher {
    private final NamedParameterJdbcTemplate db;

    public DispatchAuditPublisher(NamedParameterJdbcTemplate db, AuditServiceClient client, ObjectProvider<HostedActivityWindow> activity) {
        super(client::appendAudit, activity);
        this.db = db;
    }

    @Override
    protected List<AuditPoint> pending() {
        return db.query("""
                SELECT * FROM dispatch_events WHERE NOT audit_delivered ORDER BY id LIMIT 100
                """, (r, n) -> new AuditPoint("DISPATCH", r.getLong("id"), r.getInt("incident_id"),
                r.getTimestamp("occurred_at").toInstant(), r.getString("state"), r.getString("previous_state"),
                r.getString("actor"), r.getString("origin"), r.getString("reason"),
                r.getObject("responder_id", Integer.class), r.getObject("slot_id", Long.class),
                r.getObject("correlation_id", UUID.class)));
    }

    @Override
    protected void acknowledge(List<AuditPoint> points) {
        var ids = points.stream().map(AuditPoint::sequence).toList();
        db.update("UPDATE dispatch_events SET audit_delivered=true WHERE id IN (:ids)", Map.of("ids", ids));
    }
}
