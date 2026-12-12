package com.Incident_Service.Service;

import com.Incident_Service.FeignClient.AuditServiceClient;
import org.ercp.audit.AuditPoint;
import org.ercp.audit.AuditPublisher;
import org.ercp.hosted.HostedActivityWindow;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class ReceiptAuditPublisher extends AuditPublisher {
    private final NamedParameterJdbcTemplate db;

    public ReceiptAuditPublisher(NamedParameterJdbcTemplate db, AuditServiceClient client, ObjectProvider<HostedActivityWindow> activity) {
        super(client::appendAudit, activity);
        this.db = db;
    }

    @Override
    protected List<AuditPoint> pending() {
        var receipts = db.query("""
                SELECT incident_id, timestamp FROM incidents WHERE receipt_audited IS NOT TRUE
                AND erss_request_id IS NULL AND timestamp IS NOT NULL ORDER BY incident_id LIMIT 50
                """, (r, n) -> new AuditPoint("INTAKE", r.getInt("incident_id"), r.getInt("incident_id"),
                r.getTimestamp("timestamp").toInstant(), "REPORT_FILED", null, "SYSTEM", "INTAKE",
                "Incident receipt saved", null, null, null));
        var verified = db.query("""
                SELECT incident_id, place_verified_at, place_verified_by FROM incidents
                WHERE place_verified_at IS NOT NULL AND verification_audited IS NOT TRUE ORDER BY incident_id LIMIT 50
                """, (r, n) -> new AuditPoint("VERIFICATION", r.getInt("incident_id"), r.getInt("incident_id"),
                r.getTimestamp("place_verified_at").toInstant(), "PLACE_VERIFIED", null, r.getString("place_verified_by"),
                "DISPATCHER", "Verified place selected for the written address", null, null, null));
        receipts.addAll(verified);
        return receipts;
    }

    @Override
    protected void acknowledge(List<AuditPoint> points) {
        var receipts = points.stream().filter(p -> p.source().equals("INTAKE")).map(AuditPoint::sequence).toList();
        var verified = points.stream().filter(p -> p.source().equals("VERIFICATION")).map(AuditPoint::sequence).toList();
        if (!receipts.isEmpty()) db.update("UPDATE incidents SET receipt_audited=true WHERE incident_id IN (:ids)", Map.of("ids", receipts));
        if (!verified.isEmpty()) db.update("UPDATE incidents SET verification_audited=true WHERE incident_id IN (:ids)", Map.of("ids", verified));
    }
}
