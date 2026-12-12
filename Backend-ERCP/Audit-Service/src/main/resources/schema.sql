CREATE TABLE IF NOT EXISTS audit_events (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source text NOT NULL, source_sequence bigint NOT NULL,
    incident_id integer NOT NULL, occurred_at timestamptz NOT NULL,
    stage text NOT NULL, state text NOT NULL, previous_state text,
    actor text NOT NULL, origin text NOT NULL, reason text NOT NULL,
    responder_id integer, slot_id bigint, correlation_id uuid,
    UNIQUE (source, source_sequence)
);
CREATE INDEX IF NOT EXISTS audit_events_time ON audit_events (occurred_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS audit_events_incident ON audit_events (incident_id, occurred_at DESC, id DESC);
