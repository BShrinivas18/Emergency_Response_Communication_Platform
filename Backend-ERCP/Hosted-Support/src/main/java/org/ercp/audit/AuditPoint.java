package org.ercp.audit;

import java.time.Instant;
import java.util.UUID;

/** Source and sequence identify an immutable fact across delivery retries. */
public record AuditPoint(String source, long sequence, int incidentId, Instant occurredAt,
                         String state, String previousState, String actor, String origin,
                         String reason, Integer responderId, Long slotId, UUID correlationId) {}
