CREATE TABLE IF NOT EXISTS dispatch_cases (
 incident_id integer PRIMARY KEY, incident_type text NOT NULL, location_id integer NOT NULL,
 stage text NOT NULL, priority text NOT NULL DEFAULT 'STANDARD', capability text NOT NULL,
 duplicate_of integer REFERENCES dispatch_cases, revision bigint NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS dispatch_slots (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, incident_id integer NOT NULL REFERENCES dispatch_cases,
 capability text NOT NULL, state text NOT NULL DEFAULT 'WAITING', responder_id integer,
 version bigint NOT NULL DEFAULT 0, expires_at timestamptz, next_attempt timestamptz DEFAULT now()
);
CREATE INDEX IF NOT EXISTS dispatch_due ON dispatch_slots(next_attempt) WHERE state='WAITING';
CREATE INDEX IF NOT EXISTS dispatch_expiry ON dispatch_slots(expires_at) WHERE state='OFFERED';
CREATE UNIQUE INDEX IF NOT EXISTS dispatch_exclusive ON dispatch_slots(responder_id)
 WHERE state IN ('OFFERED','ACCEPTED','EN_ROUTE','ON_SCENE');
CREATE TABLE IF NOT EXISTS dispatch_attempts (slot_id bigint NOT NULL REFERENCES dispatch_slots, responder_id integer NOT NULL, PRIMARY KEY(slot_id,responder_id));
CREATE TABLE IF NOT EXISTS dispatch_events (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, incident_id integer NOT NULL REFERENCES dispatch_cases,
 slot_id bigint, responder_id integer, previous_state text, state text NOT NULL, actor text NOT NULL,
 origin text NOT NULL, reason text NOT NULL, correlation_id uuid NOT NULL, occurred_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX IF NOT EXISTS dispatch_event_case ON dispatch_events(incident_id,id);
ALTER TABLE dispatch_events ADD COLUMN IF NOT EXISTS audit_delivered boolean NOT NULL DEFAULT false;
CREATE INDEX IF NOT EXISTS dispatch_audit_pending ON dispatch_events(id) WHERE NOT audit_delivered;
