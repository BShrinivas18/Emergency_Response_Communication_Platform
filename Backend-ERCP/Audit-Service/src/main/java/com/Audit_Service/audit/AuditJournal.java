package com.Audit_Service.audit;

import org.ercp.audit.AuditPoint;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Service
public class AuditJournal {
    public record Entry(long id, int incidentId, Instant occurredAt, String stage, String state,
                        String previousState, String actor, String origin, String reason,
                        Integer responderId, Long slotId, UUID correlationId) {}
    public record StageTotal(String stage, String label, String description, long count) {}
    public record Page(List<StageTotal> stages, List<Entry> events, Long nextCursor) {}
    private static final int PAGE_SIZE = 40;
    private final NamedParameterJdbcTemplate db;

    public AuditJournal(NamedParameterJdbcTemplate db) {
        this.db = db;
    }

    @Transactional
    public void append(List<AuditPoint> points) {
        if (points == null || points.isEmpty() || points.size() > 100)
            throw new IllegalArgumentException("Expected up to 100 audit events");
        var batch = points.stream().map(p -> {
            if (p == null || p.incidentId() <= 0 || p.sequence() <= 0 || p.occurredAt() == null ||
                    !Set.of("INTAKE", "VERIFICATION", "DISPATCH").contains(p.source()))
                throw new IllegalArgumentException("Missing event identity");
            return new MapSqlParameterSource().addValue("source", p.source()).addValue("seq", p.sequence())
                    .addValue("incident", p.incidentId()).addValue("at", Timestamp.from(p.occurredAt()))
                    .addValue("stage", AuditStage.forState(p.state()).name()).addValue("state", p.state())
                    .addValue("previous", p.previousState()).addValue("actor", p.actor()).addValue("origin", p.origin())
                    .addValue("reason", p.reason()).addValue("responder", p.responderId())
                    .addValue("slot", p.slotId()).addValue("correlation", p.correlationId());
        }).toArray(MapSqlParameterSource[]::new);
        db.batchUpdate("""
            INSERT INTO audit_events(source,source_sequence,incident_id,occurred_at,stage,state,
                previous_state,actor,origin,reason,responder_id,slot_id,correlation_id)
            VALUES (:source,:seq,:incident,:at,:stage,:state,:previous,:actor,:origin,:reason,:responder,:slot,:correlation)
            ON CONFLICT (source,source_sequence) DO NOTHING
            """, batch);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page browse(Integer incidentId, AuditStage stage, Long before) {
        var params = new MapSqlParameterSource();
        String where = " WHERE true";
        if (incidentId != null) {
            where += " AND incident_id=:incident";
            params.addValue("incident", incidentId);
        }
        Map<String, Long> counts = new HashMap<>();
        db.query("SELECT stage,count(*) FROM audit_events" + where + " GROUP BY stage", params,
                (org.springframework.jdbc.core.RowCallbackHandler) r -> counts.put(r.getString(1), r.getLong(2)));
        var totals = Arrays.stream(AuditStage.values()).map(s ->
                new StageTotal(s.name(), s.label, s.description, counts.getOrDefault(s.name(), 0L))).toList();
        if (stage != null) {
            where += " AND stage=:stage";
            params.addValue("stage", stage.name());
        }
        if (before != null) {
            where += " AND (occurred_at,id) < (SELECT occurred_at,id FROM audit_events WHERE id=:before)";
            params.addValue("before", before);
        }
        params.addValue("limit", PAGE_SIZE + 1);
        var rows = db.query("SELECT * FROM audit_events" + where + " ORDER BY occurred_at DESC,id DESC LIMIT :limit",
                params, (r,n) -> new Entry(r.getLong("id"), r.getInt("incident_id"), r.getTimestamp("occurred_at").toInstant(),
                        r.getString("stage"), r.getString("state"), r.getString("previous_state"), r.getString("actor"),
                        r.getString("origin"), r.getString("reason"), r.getObject("responder_id", Integer.class),
                        r.getObject("slot_id", Long.class), r.getObject("correlation_id", UUID.class)));
        boolean more = rows.size() > PAGE_SIZE;
        return new Page(totals, more ? rows.subList(0, PAGE_SIZE) : rows, more ? rows.get(PAGE_SIZE-1).id() : null);
    }
}
