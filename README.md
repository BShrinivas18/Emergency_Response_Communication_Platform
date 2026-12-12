# Emergency Response Communication Platform

A person reports an incident and receives a reference. A dispatcher reviews the location and decides what help is needed. The platform offers the work to the nearest eligible responder, the responder reports progress, and the dispatcher closes the case. Staff can follow the decisions and their timestamps in the audit dashboard.

The hosted testing environment runs **five backend services** on Render, an Angular website on Vercel and seven application databases on Neon PostgreSQL. Use fictional reports on the testing site. In India, **112** is the emergency number. [Testing website](https://ercp-testing.vercel.app) · [Manual testing guide](docs/free-tier-testing.md) · [Run in Codespaces](docs/codespaces.md)

## Incident flow map

Read from top to bottom. **A receipt means Intake committed the report. A crew is assigned when a responder accepts an offer.** The browser uses the same gateway for the public form, dispatcher dashboard and responder dashboard.

```mermaid
sequenceDiagram
    actor Web as Browser
    participant G as Gateway
    participant I as Incident Intake
    participant D as Dispatch + Location
    participant V as Victim
    participant A as Audit

    Web->>G: Submit report with retry key
    G->>I: POST /incidents/create
    I->>I: Commit receipt and pending work
    I-->>G: 201 Created with incident ID
    G-->>Web: Show receipt

    par Dispatch handoff
        I->>D: Open case under the incident ID
    and GPS supplied
        I->>D: Resolve coordinates, then deliver location to case
    and Contact supplied
        I->>V: Attach callback details by incident ID
    and Receipt audit
        I->>A: Publish REPORT_FILED
    end

    opt Written address awaiting confirmation
        Web->>G: Dispatcher chooses a verified place
        G->>I: Confirm place for the incident
        I->>D: Resolve place and update case location
    end
    Web->>G: Dispatcher requests capability, priority and unit count
    G->>D: TRIAGE with current case revision
    D->>D: Rank crews and reserve one per filled slot
    Web->>G: Responder reads offers and accepts
    G->>D: ACCEPT with current slot version
    Web->>G: Responder marks en route, then on scene
    G->>D: Update slot and case stage
    Web->>G: Dispatcher resolves, then closes
    G->>D: Release crews on resolution and record closure
    D-->>A: Publish committed transitions throughout the case
    Web->>G: Open admin audit timeline
    G->>A: Read events for the incident ID
    A-->>G: Matching audit events
    G-->>Web: Show timeline
```

## Service ownership

| Backend and local port | Responsibilities | Database and principal records |
| --- | --- | --- |
| **Gateway** · `ercp-gateway` · `8888` | Routes the website's `/api` requests. Authenticates staff, issues JWTs, checks roles and responder ownership, and resets responder passwords. | `ercp_gateway.users` holds usernames, password hashes, roles and credential revisions. |
| **Incident Intake** · `ercp-incident` · `8080` | Validates reports, returns receipts, records address confirmations and delivers pending work. Its incident board can show a report before Dispatch acknowledges it. | `ercp_incident.incidents` holds the original report, retry key and digest, location and victim references, and delivery state. |
| **Dispatch** · `ercp-responder` · `8081` | Owns responder profiles, positions, qualifications, triage, offers, assignments and case transitions. Its embedded Location module serves address search, coordinate resolution and distance calculations. | `ercp_responder` owns `responders`, `responder_events` and the `dispatch_*` tables. A separate connection pool accesses `locations` and `verified_places` in `ercp_location`. |
| **Victim** · `ercp-victim` · `8082` | Stores optional callback details against a report. Also hosts the legacy contact-profile form, `POST /user/create`. Staff sign-ins are created at the Gateway. | `ercp_victim.victims` stores incident contacts. The embedded profile module uses its own pool for `ercp_user.users`. |
| **Audit** · `ercp-log` · `8084` | Collects intake, verification and dispatch events. Serves the admin timeline filtered by incident and stage, and retains the legacy log read API. | `ercp_log.audit_events` is the central journal. Older free-text records live in `logs`. |

The table uses `database.table` to show ownership. The backends use Java 21 and Spring Boot. Gateway routes requests with Spring Cloud Gateway MVC. Cross-service calls use HTTP through OpenFeign clients. Spring Data JPA maps domain records, while Spring JDBC executes the explicit SQL for worker claims, reservations and audit delivery. [Backend build](Backend-ERCP/pom.xml) · [Gateway routes](Backend-ERCP/Api-Gateway-Server/src/main/resources/application-hosted.yml)

Intake and Dispatch share a Docker image and run in separate JVMs selected by `ERCP_CORE_ROLE`. Dispatch calls the embedded Location module in process. Victim does the same for the legacy User module. The default hosted and local launchers use explicit service URLs. [Render service definitions](render.yaml) · [Core launcher](deploy/start-core.sh) · [Local launcher](scripts/start-services.ps1)

## Low-level design

### 1. Accept a report and issue a receipt

The Angular form sends a detailed report with an address, a selected directory place or device coordinates. Quick SOS requires device coordinates. `IncidentController` calls `IntakeStore.receive`, which validates the data and saves the `NEW` incident and its pending deliveries in one PostgreSQL transaction. The HTTP response carries the incident ID once that transaction commits.

For requests with a UUID `Idempotency-Key`, Intake acquires a transaction-scoped advisory lock for the key and compares a SHA-256 digest of the normalized report fields. A retry with the same contents returns the original receipt. Reusing the key for different contents returns `409 Conflict`. Requests without a key create a new report on each submission. [Receipt implementation](Backend-ERCP/Incident-Service/src/main/java/com/Incident_Service/Service/IntakeStore.java)

### 2. Deliver the report, location and contact

`IntakeDelivery` runs three jobs against the incident row. Each job has its own due time and attempt counter. A worker claims a row with `FOR UPDATE SKIP LOCKED`, commits the claim, calls the destination over HTTP, then acknowledges the matching attempt. The claim expires after 90 seconds. Failed calls back off to a maximum of five minutes.

| Job | Destination and effect of a retry |
| --- | --- |
| Dispatch | Internal `POST /responders/assign-responder` opens one `dispatch_cases` row keyed by `incident_id`. A repeat can fill a missing location on the same case. The case enters `TRIAGE_PENDING`. |
| Location | Dispatch's embedded Location module finds or creates the coordinate record. Intake saves the resulting `location_id` and schedules another dispatch handoff. For a written address awaiting confirmation, staff select a directory entry through `PUT /incidents/{id}/verified-place/{placeId}`. |
| Contact | Internal `PUT /victims/internal/incidents/{id}` returns a victim ID. A unique `source_incident_id` makes a replay return the existing record. After acknowledgement, Intake stores the reference and clears the staged personal details. |

The common incident ID connects records across databases. Each service commits locally. If Dispatch is down, Intake can still issue receipts while Gateway and the intake database are available. The board shows `PENDING` or `AWAITING_ACK` until delivery succeeds. Free-tier sleep can delay retries until activity resumes. [Delivery worker](Backend-ERCP/Incident-Service/src/main/java/com/Incident_Service/Service/IntakeDelivery.java) · [Failure and recovery guide](docs/report-delivery.md)

### 3. Find a place and offer the right crew

**Address search** queries the verified place directory. PostgreSQL converts the search text into a 256-dimensional vector of hashed character trigrams. pgvector ranks stored addresses by cosine distance and returns up to five matches. Each match has a PostGIS geographic point. A person can select a match or submit the written landmark for staff review. [Directory schema and indexes](scripts/sql/address-directory.sql) · [Search and distance queries](Backend-ERCP/Location-Service/src/main/java/com/Location_Service/Controller/PlaceDirectoryController.java)

**Triage** requires a confirmed location ID. The incident type suggests a capability such as `FIREFIGHTER` for fire or `PARAMEDIC` for a medical emergency. The dispatcher confirms the capability, priority, reason and unit count. A `TRIAGE` or subsequent `ADD` command creates one slot per requested unit, from 1 to 10 per command.

**Assignment** runs automatically for each waiting slot.

1. Find available, unassigned responders of the requested type. Rank their recorded positions by geographic distance to the incident, breaking ties by responder ID. Hosted Dispatch uses PostGIS distances in metres. It can rank stored coordinates with a Haversine calculation if the spatial query fails.
2. Reserve the first eligible candidate with a conditional database update. It rechecks availability, location, qualification expiry, archive status and position freshness (12 hours by default). A responder already tried for that slot is excluded. A partial unique index limits a responder to one active slot across cases.
3. Create an offer with a 120-second default deadline. Acceptance changes the responder to `ASSIGNED`. A decline or timeout releases the reservation and requeues the slot. With no eligible candidate, Dispatch records `REVIEW_REQUIRED` and schedules the next attempt after 30 seconds.

[Dispatch rules and transitions](Backend-ERCP/Responder-Service/src/main/java/com/Responder_Service/Service/DispatchService.java) · [Proximity ranking](Backend-ERCP/Responder-Service/src/main/java/com/Responder_Service/Service/ResponderService.java)

### 4. Track the case, individual units and audit trail

| Record | Key and relationship | Updates |
| --- | --- | --- |
| `dispatch_cases` | One row per intake `incident_id` | A typical single-unit case follows `RECEIVED → TRIAGE_PENDING → AWAITING_DISPATCH → ASSIGNMENT_OFFERED → DISPATCHED → EN_ROUTE → ON_SCENE → RESOLVED → CLOSED`. Cancellation is a separate terminal path. |
| `dispatch_slots` | One case has one or more slots after triage | Each slot tracks its responder, state, version and offer deadline. With multiple crews, the case reflects the most advanced active slot. Resolution completes outstanding slots and releases reserved crews. |
| `dispatch_attempts` | Composite key `(slot_id, responder_id)` | Remembers who has already been offered that slot, including after a decline or timeout. |
| `dispatch_events` | Event ID plus incident ID and optional slot and responder IDs | Each transition writes an event in the same transaction and advances the case revision. Events from one command share a correlation ID. |
| `audit_events` | Unique `(source, source_sequence)` | Intake publishes saved receipts and place confirmations. Dispatch publishes committed events. Audit stores the original time, actor, stage and reason. Replaying an acknowledged batch produces one copy of each event. |

Dispatcher commands carry the case `revision`. Responder replies carry the slot `version`. Dispatch locks the case, checks the supplied revision or version and rejects stale actions with `409`. A responder can then refresh the current offer. The audit view can lag during delivery and catch up from the producers' committed records. [Dispatch schema](Backend-ERCP/Responder-Service/src/main/resources/dispatch-schema.sql) · [Audit schema](Backend-ERCP/Audit-Service/src/main/resources/schema.sql) · [Audit points by stage](docs/incident-audit.md)

## API and dashboard entry points

Paths below are relative to the gateway. The hosted website prefixes them with `/api`.

| Caller | Main endpoints | What the user sees |
| --- | --- | --- |
| Reporter | `GET /locations/places?q=…`, `POST /incidents/create` | Address suggestions, report form and receipt. |
| Staff | `POST /login` | The gateway authenticates the account and issues a signed JWT. |
| Admin / dispatcher | `GET /incidents/board`, `GET /responders/dispatch/cases/{id}`, `POST /responders/dispatch/cases/{id}/actions` | Intake delivery status, live slots, triage, additional units, retry, duplicate linking, resolution and closure. |
| Responder | `POST /responders/{id}/position`, `GET /responders/{id}/offers`, `POST /responders/{id}/offers/{slot}` | Confirm position, accept or decline an offer, and report field progress. |
| Admin managing crews | `POST /responders/create`, `PUT /responders/{id}`, `DELETE /responders/{id}`, `POST /register`, `POST /staff/responder-password` | Manage profiles and sign-ins, preview a crew dashboard and reset a password. Deletion archives an idle responder and preserves history. |
| Admin reviewing a case | `GET /audit/events?incidentId={id}` | The timeline at `/admin/audit` groups intake, triage, assignment, field response, resolution, closure and exceptions. |

The gateway enforces role and responder ownership checks. It derives the audit actor from the authenticated identity. Hosted service-to-service requests carry an internal token, and the gateway blocks browser access to internal delivery endpoints. Gateway staff passwords are BCrypt hashes. An admin reset issues a replacement and increments the credential revision to invalidate older sessions. [Gateway access rules](Backend-ERCP/Api-Gateway-Server/src/main/java/com/Api_Gateway_Server/Config/SecurityConfig.java) · [Hosted routes](Backend-ERCP/Api-Gateway-Server/src/main/resources/application-hosted.yml) · [Frontend routes](Frontend-ERCP/emergency-response-platform/src/app/app.routes.ts)

## Verify the flow

For a manual run, submit a fictional fire at **Training Square, Bengaluru (demo)**, keep the receipt ID, triage it as an admin and accept the offer in a separate responder session. After resolution and closure, look up the same ID in the audit view and check that the crew is available again. The hosted regression exercises this path through Vercel, including receipt replay, access controls, private callback delivery, nearest-crew selection and audit delivery. [Manual steps and recorded results](docs/free-tier-testing.md) · [End-to-end test](scripts/check-hosted-workflow.py)
