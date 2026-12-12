# From report to responder

The testing platform accepts reports through the gateway. Incident owns the receipt, Responder owns dispatch cases and unit reservations, and Audit owns the operator timeline. Keeping these processes separate lets a dispatcher continue receiving reports during a responder outage. The hosted backend has five deployments. Intake and Dispatch use the same core image in separate processes. Location operations run in Dispatch against the existing location database. Gateway, Victim and Audit run independently.

## Who does what

1. A person submits a detailed report with an address or GPS, or sends a Quick SOS with GPS. The gateway forwards the request to Incident.
2. Incident commits the original location, the incident reference and its outstanding work in a single transaction. Only then does the caller receive a reference. The public receipt contains no callback details or promise of a crew.
3. A dispatch worker sends the incident to Responder. A separate worker registers submitted GPS coordinates with Location. Dispatch can open the case with a pending location. If GPS arrives later, a subsequent delivery updates the same case.
4. For a written address, the dispatcher searches the place directory and confirms the matching location. The dispatcher checks the required capability, priority and unit count, then completes triage. Both detailed reports and Quick SOS require this decision.
5. Responder uses proximity and availability to offer the work to a qualified unit. An offer reserves a unit. Acceptance records the assignment. The crew can then mark itself en route and on scene. The dispatcher resolves and closes the incident.
6. Audit receives the committed intake, verification and dispatch events independently. Staff can use the incident reference to follow the timeline. In India, the public emergency number is **112**. Online test reports stay within the testing platform.

## What happens during failures

| Failure | Reporter or dispatcher experience | Recovery |
| --- | --- | --- |
| Gateway, Incident or intake database unavailable | The browser shows an unconfirmed submission. | Retrying the same submission in the open form uses the same key. If the first attempt committed, the caller gets its original reference. |
| Response lost after database commit | The reporter may see a timeout even though the report is saved. | Identical requests with the same key return the original receipt. A changed payload with that key returns HTTP 409. |
| Responder unavailable | Incident can still issue receipts. The incident board reads saved reports separately and indicates when live dispatch status is unavailable. | Dispatch deliveries resume against the same incident IDs. A repeated delivery can fill a missing location without opening a second case. |
| Location lookup unavailable while Dispatch is running | GPS and written addresses remain on the receipt. Dispatch can see the case. Triage that needs a verified location waits. | The GPS worker retries automatically. A dispatcher can retry written-address verification when the directory returns. If the whole Dispatch process stops, the Responder outage behavior above applies. |
| Victim unavailable | Intake and dispatch continue. Authorized staff may see callback details only after delivery. | Staged contact data is delivered using the incident ID. The worker clears the temporary contact fields on acknowledgement. |
| Audit unavailable | Intake and dispatch continue. The journal can lag the incident board. | The existing audit publisher replays committed stages using their source identities. |

## Delivery and retry contract

Public clients can send a UUID in the `Idempotency-Key` header to `POST /incidents/create`. The browser keeps the key for an unchanged form submission and reuses the original GPS fix for a Quick SOS retry. Closing the form or refreshing the page loses the in-memory retry state. Clients omitting the header remain compatible and each call creates a new report.

The incident row carries separate due times for dispatch, GPS resolution and optional contact delivery. A short PostgreSQL claim using `FOR UPDATE SKIP LOCKED` lets multiple workers share due work. The worker releases the database connection before calling the destination. A failed call backs off up to five minutes. A crashed worker's claim expires after 90 seconds. The attempt number fences stale acknowledgements. Earlier unsynchronized dispatch records are eligible on startup. Simulator records remain outside these queues.

Pending personal details exist temporarily in the Incident database and move to the Victim database after acknowledgement. Restrict access to both databases and their backups. The board and audit events omit contact details.

## Testing and production boundaries

Local fault injections against the earlier implementation showed that an unavailable Location or Victim could prevent a receipt, a slow Audit call delayed the response after commit, and resubmitting the same report could create two incidents. The regression suite exercises the new receipt path with real PostgreSQL and controlled peer failures. The hosted synthetic drill checks the ordinary gateway-to-audit workflow. Neither replaces a capacity or regional failover exercise.

The free deployment sleeps when idle. Its background delivery also pauses after the testing activity window closes and resumes when traffic returns. For operational use, run multiple always-on gateway and intake replicas, keep delivery workers active, reserve database and HTTP capacity for intake, provision database failover and rehearse recovery. Alert a staffed operator on intake write failures, oldest unacknowledged dispatch, missing location, and unresolved cases with no accepted unit. Set thresholds with the dispatch team and test a burst of reports during a downstream outage before setting a response-time commitment. [Render free service behavior](https://render.com/docs/free)
