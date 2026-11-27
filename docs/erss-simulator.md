# ERCP 2.0 and the ERSS-112 simulator

ERCP 2.0 targets an authorized integration with India’s Emergency Response Support System. This first implementation runs locally with a fictional SOS and a simulator. The Ministry of Home Affairs describes secure API exchange and recommends push delivery in section 3 of its [ERSS 2.0 guidelines](https://www.mha.gov.in/files/inline-documents/GuidelinesERSS20_03112026.pdf).

## Run the local demo

Follow the prerequisites in [Local Runtime Repair](stabilization/RUNTIME_REPAIR.md). If the workspace stack is already running, stop it before using the demo ports. From the repository root, run the simulator with the following command.

```powershell
./scripts/start-local.ps1 -ErssSimulator
```

Open [the simulator](http://127.0.0.1:4200/erss-simulator) after the gateway and Incident Service register. Select **Submit test report**. The receipt shows the platform incident number. Sign in as `local-admin` with `localAdminPassword` from `.local-run/secrets.json` and open **Incident Management**. Reload the page to see the handoff state and the separate `SIM-` case reference. The demo uses the `ercp_ersssim` database prefix and leaves the ordinary local databases available for the standard startup command.

To practice outage recovery, start with `-ErssSimulator -SimulateErssOutage`. Submit a test report and refresh Incident Management until it shows **Retrying simulator handoff**. Stop the local stack with `./scripts/stop-local.ps1`, then start it again with `-ErssSimulator`. Use the same database prefix if you set one. The saved report should progress to **Simulator acknowledged** after its next retry, with the same platform incident number. Retry delays start at 2 seconds and cap at 60 seconds.

## Test proximity-based dispatch locally

Use PowerShell 7 on Windows with Java 21 (`JAVA_HOME`), Maven, Node/npm, and PostgreSQL 18. If PostgreSQL is installed in a different directory, set `PG_BIN` to its `bin` directory. From the repository root, install the frontend dependencies on a fresh checkout.

```powershell
npm ci --prefix Frontend-ERCP/emergency-response-platform
```

The startup script builds Maven modules offline. If Maven's dependency cache is empty, warm it once with network access.

```powershell
Get-ChildItem -LiteralPath Backend-ERCP -Directory | ForEach-Object {
  $pom = Join-Path $_.FullName 'pom.xml'
  if (Test-Path -LiteralPath $pom) {
    mvn -B -f $pom -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw "Maven build failed for $($_.Name)" }
  }
}
```

Start the full stack with an isolated database prefix. Choose a fresh suffix if you previously used this prefix for the synthetic workflow. Run the readiness check after all services have registered.

```powershell
./scripts/start-local.ps1 -ErssSimulator -DatabasePrefix ercp_proximitydemo
./scripts/check-local.ps1
```

The readiness check should report HTTP 200 for the frontend, gateway, and authenticated API calls, plus HTTP 401 for an anonymous incident read. If a service is still registering, wait for startup and retry the check. The gateway listens at [port 8888](http://127.0.0.1:8888/) and the frontend at [port 4200](http://127.0.0.1:4200/).

Sign in to the frontend as `local-admin` using `localAdminPassword` in your local `.local-run/secrets.json`. The readiness check also uses these credentials. Keep the credentials file private.

### Browser walkthrough

1. In **Responder Management**, create three **FIREFIGHTER** profiles with distinct names and fictional station labels. Use latitude `0` for all three. Give the first profile longitude `20.5`, the second `20.1`, and the third `20.01`.
2. For the third profile, use **Create responder sign-in** and enter the exact profile name as the username. Set a local test password.
3. On the public home page, choose **Report an incident**. Submit a fictional **Fire** report at latitude `0`, longitude `20.001`. The page should show a report reference.
4. Sign in as the third responder and open the current assignment. It should show that report. Request an additional **FIREFIGHTER**. The responder at longitude `20.1` should be assigned. Requesting a **PARAMEDIC** should show that nobody of that type is available.
5. Mark the original responder **On route** and **On scene** and check their history for the assignment and status changes. In the staff console, the incident should be **IN_PROGRESS**.

Dispatch ranks responders using the saved response point and great-circle distance. Capability and availability take priority. Where coordinates are unavailable, dispatch uses capability and responder ID.

### Automated workflow

On an empty test database, run the same workflow through the loopback API gateway.

```powershell
./scripts/check-local-workflow.ps1 -CreateSyntheticFixture -CheckErssSimulator
```

The script verifies staff sign-in, proximity for primary and additional dispatch, exclusion of a closer off-duty firefighter and a closer police officer from primary fire dispatch, the unavailable-type response, and responder history. It also checks simulator acknowledgement and replay without platform responder assignment. Run either the browser walkthrough or the automated workflow first on a fresh prefix. The automated check retains its fixtures and refuses to write if incident or responder records already exist.

Use `./scripts/stop-local.ps1` when finished. Per-service logs and fixture credentials are under `.local-run/`.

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
