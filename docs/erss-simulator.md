# ERCP 2.0 and the ERSS-112 simulator

ERCP 2.0 targets an authorized integration with India’s Emergency Response Support System. This first implementation runs locally with a fictional SOS and a simulator. The Ministry of Home Affairs describes secure API exchange and recommends push delivery in section 3 of its [ERSS 2.0 guidelines](https://www.mha.gov.in/files/inline-documents/GuidelinesERSS20_03112026.pdf).

## Run the local demo

Follow the prerequisites in [Local Runtime Repair](stabilization/RUNTIME_REPAIR.md). If the workspace stack is already running, stop it before using the demo ports. From the repository root, run the simulator with the following command.

```powershell
./scripts/start-local.ps1 -ErssSimulator
```

Open [the simulator](http://127.0.0.1:4200/erss-simulator) after the gateway and Incident Service register. Select **Submit test report**. The receipt shows the platform incident number. Sign in as `local-admin` with `localAdminPassword` from `.local-run/secrets.json` and open **Incident Management**. Reload the page to see the handoff state and the separate `SIM-` case reference. The demo uses the `ercp_ersssim` database prefix and leaves the ordinary local databases available for the standard startup command.

To practice outage recovery, start with `-ErssSimulator -SimulateErssOutage`. Submit a test report and refresh Incident Management until it shows **Retrying simulator handoff**. Stop the local stack with `./scripts/stop-local.ps1`, then start it again with just `-ErssSimulator`. The saved report should progress to **Simulator acknowledged** after its next retry, with the same platform incident number. Retry delays start at 2 seconds and cap at 60 seconds.

## What the proof of concept covers

- The opt-in `POST /incidents/erss-simulator` accepts a UUID `requestId`, incident `type`, and an `incidentLocation` with valid coordinates, a landmark, or both. The normal demo page submits fictional data and does not request access to the device’s location.
- PostgreSQL commits the incident and the pending handoff in the same row before HTTP `202 Accepted`. Concurrent replays with the same UUID and content get the same incident number. Reusing the UUID for different content returns HTTP `409 Conflict`.
- A background worker processes due handoffs. It saves the simulator reference and acknowledgement time separately from the platform incident lifecycle. The acknowledgement means only that the simulator accepted the test message.
- The backend simulator is opt-in and has no external transport. The demo does not use platform responders. The 112 link opens the device’s dialer for the user to act on.

The official integration still needs authorization from the relevant ERSS authority and the approved endpoint, schema, authentication, and acknowledgement specifications. Inbound case and dispatch updates, production retry and escalation procedures, and availability and latency measurements are outside this proof of concept.

## Run the PostgreSQL tests

```powershell
./scripts/setup-postgres.ps1 -DatabasePrefix ercp_ersstest
$env:ERSS_TEST_POSTGRES = 'true'
$env:RDS_PASSWORD = (Get-Content -LiteralPath '.local-run/secrets.json' -Raw | ConvertFrom-Json).databasePassword
mvn -B -o -f Backend-ERCP/Incident-Service/pom.xml '-Dtest=IncidentIntakeTest,ErssSimulatorPostgresTest' test
```
