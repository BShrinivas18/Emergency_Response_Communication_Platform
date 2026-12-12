# Incident audit

Open **Admin → Audit** for the case journal. Search by incident ID, select a stage, or open an event to see its previous state and correlation ID. Counts are recorded events. The same responder action can advance both a resource slot and the overall case. All display times are India Standard Time.

| Stage | Audit points | Recorded evidence |
| --- | --- | --- |
| Intake | Report saved, dispatch case opened | Incident ID, source and original time, including written-address reports awaiting dispatch |
| Triage | Triage pending, verified place selected, dispatch location confirmed, resources requested | Dispatcher or system identity, reason and slot. Newly requested slots include qualification and priority |
| Assignment | Unit offered, case awaiting acknowledgement, unit accepted, case dispatched | Responder ID, slot ID, actor and correlation ID |
| Field response | Unit and case en route or on scene | Field actor, time and state transition |
| Resolution | Resource slot completed, incident resolved | Dispatcher decision and reason, affected slots and responders |
| Closure | Resolved case closed | Closing actor, reason and timestamp |
| Exceptions | Decline, timeout, manual retry, review needed, duplicate linked, cancellation | Reason, actor and relevant case or unit. New duplicate links include the original case ID |

The intake database holds the committed receipt. The dispatch database writes its events in the same transaction as each transition. Each producer delivers unsent events in bounded batches to Audit Service. The audit database enforces uniqueness on the source and its sequence number. A retry after a lost acknowledgement leaves one copy. An outage can delay the dashboard while reporting and dispatch continue. Refresh to see newly delivered events.

Existing incident receipts and dispatch events are imported with their original timestamps. Historical records show the facts their source retained. Older location approvals, priorities or duplicate targets cannot be reconstructed from absent evidence. Simulator reports are excluded. Existing free-text log records remain available through the legacy read API.

## Service review

| Service | Role in the application |
| --- | --- |
| Gateway | Staff authentication, role and responder ownership checks, public API routing |
| Incident | Public intake, receipt, address confirmation and dispatch handoff |
| Responder | Crew availability, proximity assignment, offers and case transitions |
| Location | Written-address matching, verified places and PostGIS distances |
| Victim | Optional person/contact data supplied with an incident. It is required when this feature is used |
| Audit | Independent append-only history, filters and admin dashboard |
| Standalone User | Legacy API. Staff accounts belong to the gateway. The core startup and warm-up commands omit this service |
| Eureka | Discovery in local and Codespace launches. Hosted services use explicit URLs |

The six core hosted applications use the existing free infrastructure. The audit deployment reuses the Render resource `ercp-log`, the `ercp_log` database and port 8084 for local launches. The legacy User resource and database are retained. During a Codespace upgrade, stop the old stack before starting the renamed service on the same port.

India's nationwide emergency number is **112**. The testing application accepts fictional reports. The **Call 112** link opens the device dialler. [Ministry of Home Affairs](https://www.mha.gov.in/emergency-response-support-system-erss)

See [From report to responder](report-delivery.md) for receipt, triage and recovery behavior.
