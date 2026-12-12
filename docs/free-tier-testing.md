# Free hosted testing

This deployment uses Vercel Hobby for Angular, Render Free for five Java processes,
and Neon Free PostgreSQL 17 in Singapore. It is a testing environment: idle services
sleep, and dispatch retries may pause. It is unsuitable for operating a real emergency service.

## Service boundaries

| Deployment | Existing Render name | Operations |
| --- | --- | --- |
| Gateway | `ercp-gateway` | Login, authorization and public API routing |
| Intake | `ercp-incident` | Save the receipt and pending work in the same transaction |
| Dispatch | `ercp-responder` | Responder management, triage, assignments, location CRUD, address search and proximity |
| Victim | `ercp-victim` | Incident contact information and legacy contact profile creation |
| Audit | `ercp-log` | Audit journal and legacy log routes |

The website and gateway API keep their URLs. Internal clients of the former location host can use the same paths on Dispatch. The legacy form-encoded `POST /user/create` accepts the same fields on Victim with the internal token, or through the gateway with an admin login. It creates a contact profile in `ercp_user`. Staff accounts still use `POST /register` and `POST /login` on the gateway.

Intake runs independently of Dispatch and Location. A dispatch outage leaves incoming reports queued. The dispatcher still verifies ambiguous locations and completes triage. The platform then offers work to the nearest eligible responder and waits for acceptance.

## Start a manual test

The [testing site](https://ercp-testing.vercel.app) uses the hosted Render services
and Neon databases. You can use it without starting any local application services.
After a period of inactivity, run this command once from the repository root with Python 3.

```powershell
python scripts/check-hosted-workflow.py --warm-only
```

Wait for all five services to report `UP`. The local `.local-run/hosted/secrets.json`
contains the test admin password. The keys in `.local-run/hosted/demo-responders.json`
are the six responder usernames. Each entry contains the password and responder ID.

1. Open **Report an incident**, choose **Fire**, and enter **Training Square**.
   Use **Find matching places**, select **Training Square, Bengaluru (demo)**,
   submit once and keep the incident ID.
2. Open [Staff sign-in](https://ercp-testing.vercel.app/login) as `test-admin`.
   Use a separate browser profile or private window for the responder.
   A crew's confirmed position expires after 12 hours. For a later drill, have
   each demo firefighter choose **Confirm current response point** before triage.
3. On the admin dashboard, triage the report for one firefighter. Sign in as the
   assigned responder and accept the offer within two minutes. Mark the crew
   en route and then on scene.
4. Return to the admin dashboard, resolve and close the case, and review its
   history. The responder should be available again.

## Deployment configuration

- Branch: `feature/free-tier-testing`.
- Render Blueprint: `render.yaml` in the repository root. Every service explicitly uses `plan: free`.
- Intake and Dispatch use `deploy/Core.Dockerfile` and select their executable with `ERCP_CORE_ROLE`. Gateway, Victim and Audit use `deploy/Dockerfile` and its `SERVICE` build argument.
- Hosted settings: `deploy/hosted.properties` and the gateway's `application-hosted.yml`.
- Vercel root: `Frontend-ERCP/emergency-response-platform`.
- Vercel build: `npm ci`, then `npm run build`.
- Vercel output: `dist/emergency-response-platform/browser`.

Create the Render Blueprint from this branch, supply the required environment
variables below, and wait for all services to become healthy. Once Render assigns
the gateway URL, generate the Vercel routing configuration:

```powershell
./scripts/configure-vercel.ps1 -GatewayUrl 'https://YOUR-GATEWAY.onrender.com'
```

Commit the resulting `vercel.json`. `/api/*` is forwarded to the gateway, API
responses cannot be cached, and Angular routes fall back to `index.html`.
The current Vercel deployment uses the stable testing URL above. Deploy the testing
branch to the same project's production target to update that URL. The Render
Blueprint uses a public-repository import. For backend changes, use **Manual Deploy
→ Deploy latest commit** on the affected service and verify the live commit.

## Database layout

Neon project: `ercp-testing` (`billowing-morning-40990773`).
Database branch: `testing` (`br-silent-sunset-bilow7tr`).
Compute is fixed at 0.25 CU and uses the Free plan's automatic scale to zero.

| Service | Database | Database login |
| --- | --- | --- |
| API gateway | `ercp_gateway` | `ercp_gateway_app` |
| Incidents | `ercp_incident` | `ercp_incident_app` |
| Responders and dispatch | `ercp_responder` | `ercp_responder_app` |
| Dispatch · locations and address search | `ercp_location` | `ercp_location_app` |
| Victims | `ercp_victim` | `ercp_victim_app` |
| Audit Service (existing database) | `ercp_log` | `ercp_log_app` |
| Victim · legacy contact profiles | `ercp_user` | `ercp_user_app` |

Dispatch opens separate connections to the responder and location databases. Victim opens separate connections to the victim and legacy profile databases. The original location and profile IDs and database roles are retained. Application logins are scoped to their own database tables and can create their
own schema objects. None has `neon_superuser`. The database owner is used only
for setup. Database credentials are never sent to the frontend.

The location database has PostGIS, pgvector, and pg_trgm, plus the verified address
directory from `scripts/sql/address-directory.sql`. A synthetic landmark,
`Training Square, Bengaluru (demo)`, is available for testing address matching.
This directory does not provide worldwide geocoding; unlisted addresses need
map confirmation or a location obtained with the user's browser permission.

JDBC connections validate the server certificate using Java's trust store.
Each service has a small connection pool which releases idle connections.
Spring creates/updates application tables on startup, preserving data across
application deployments. Local/Codespace databases are separate and are not copied.

## Secrets and URLs

Render needs a distinct `SPRING_DATASOURCE_PASSWORD` for each primary database. Dispatch also needs `ERCP_LOCATION_POOL_PASSWORD` for the existing location database. Victim needs `ERCP_DIRECTORY_POOL_PASSWORD` for the existing legacy profile database. The Blueprint
already specifies each database's URL and username. Other service URLs are wired
with Render's generated `RENDER_EXTERNAL_URL` values.

The shared environment group generates `ERCP_INTERNAL_TOKEN`. Internal APIs require
this token; only `GET /actuator/health` is public. The gateway applies normal staff
authentication and adds the service token to approved downstream requests. Health
responses show only process status and do not repeatedly query the database.

Gateway variables:

- `JWT_SECRET`: generated by Render.
- `ERCP_BOOTSTRAP_ADMIN_USERNAME`: `test-admin`.
- `ERCP_BOOTSTRAP_ADMIN_PASSWORD`: a random password of at least 16 characters.
- `CORS_ORIGINS`: the exact Vercel site origin, for example `https://your-site.vercel.app`.

Initial bootstrap creates an admin only when the user table is empty; it never
resets an existing password. Render keeps secrets between deployments. Changing
the bootstrap variable later does not reset an existing account.

Locally prepared credentials are in ignored files under `.local-run/hosted/`.
Do not commit this directory, paste its contents into build logs, or put database
secrets in Vercel frontend variables.

## Testing and free limits

After the backend is awake, provision the six synthetic crews with:

```powershell
python scripts/seed-demo-responders.py --hosted --api-url 'https://ercp-gateway.onrender.com'
```

Use the gateway URL shown by Render. If using the Vercel URL, append `/api`.
The script retains existing generated passwords in `.local-run/hosted/demo-responders.json`
and creates two firefighters plus medical, rescue, hazardous-materials, and police
responders. Use the manual walkthrough in [Codespace testing](codespaces.md), with
the hosted site and `test-admin` account in place of the Codespace preview.

Before a manual test, open each core Render service's `/actuator/health` URL and wait
for `{"status":"UP"}`. Waking services concurrently avoids serial cold starts.
Health indicates that the Java process is running; also verify login, address
search, and the authenticated dashboard to check database and service routing.
An idle service may take a minute or longer to wake. Do not repeatedly submit
an incident because an earlier submission timed out; first inspect the admin board.

Hosted background retries stop ten minutes after the last authenticated request
forwarded by the gateway. Health probes and peer retries do not extend this window.
Normal API use resumes work; timers can therefore be delayed while the test
environment sleeps. Local and Codespace launchers run continuous workers and use explicit loopback service addresses.

Render grants 750 aggregate free service-hours per workspace per calendar month.
Five active services running together consume five service-hours per elapsed hour.
Close dashboard tabs when testing ends, since polling keeps services active.
Do not configure uptime pings to defeat sleeping. Check Render's included build
and bandwidth usage; without a payment method, exceeding included usage suspends
services instead of purchasing more. Do not add a payment method for this setup.

Neon Free currently includes 1 GB of storage and 100 CU-hours per project per
month. Stored incidents and responder accounts survive service sleep and redeploys.
The database does not have Render Postgres Free's 30-day expiry.

Provider references, checked December 2026:
[Render Free](https://render.com/docs/free),
[Neon plans](https://neon.com/docs/introduction/plans),
[Vercel Hobby](https://vercel.com/docs/plans/hobby).

## Five-service cutover on December 13, 2026

The hosted drill closed case **7** before suspension and case **8** after Render
suspended `ercp-location` and `ercp-user`. Both are synthetic fire reports on
the testing site. Retrying each report returned its original receipt. Address
verification, callback delivery, dispatcher triage, the nearest eligible crew's
offer and acceptance, arrival, closure and crew release all passed. Each case
has 18 central audit records. The admin-only contact-profile form also passed
through the gateway with both old services suspended.

The local regression passed 72 backend tests and 29 frontend tests. All five
local backends returned `UP`. The gateway served sign-in, address search, both
operational boards, the audit journal and contact-profile creation.

## Validation on December 11, 2026

- All backend modules compiled with Java 21. The unit regression selection
  (`*Test,!*PostgresTest`) passed 55 tests with zero failures or errors, including
  service-token protection, idle retry windows, gateway permissions, JWT behavior,
  incident intake, responder assignment/history, and append-only logs.
- All seven application database logins connected using the Java PostgreSQL driver
  with `sslmode=verify-full` and Java's certificate trust store. Each could create
  its own schema objects and none belonged to `neon_superuser`.
- PostGIS calculated the expected sample distance and pgvector matched the synthetic
  Training Square address using the restricted location login.
- The Angular production build passed. Its initial bundle is 759.03 kB, above the
  500 kB warning threshold and below the 1 MB failure threshold.
- The Render manifest parsed with seven explicitly free services; Maven XML,
  the hosted seeder, and the Vercel configuration script passed syntax checks.

## Hosted validation on December 12, 2026

All seven Render services returned `UP`. Vercel forwarded the gateway's JSON
health response with `Cache-Control: no-store`, and the dispatcher board returned
HTTP 401 to an anonymous request. Application routes on all six downstream
services also returned HTTP 401 when contacted directly without credentials.
The browser found and selected the Training
Square landmark. The hosted gateway requests an uncompressed response from its
upstream services to keep address and responder requests working through Render.

All six demo responder logins were provisioned. The end-to-end test through
Vercel created incident **1**, triaged it as a fire, and verified that the nearer
of two available firefighters, `demo-engine-01`, received the offer. The
responder accepted, went en route and arrived. The dispatcher resolved and
closed the case. A separate query in Neon confirmed the closed case, released
responder and 15 audit events. The case remains available in the admin dashboard.

The separate Java regression run passed all 63 selected tests with zero failures,
errors or skips. Eight exercised isolated local PostgreSQL fixtures for incident
handoff, location proximity, dispatch transitions and responder assignment. The
temporary local database was stopped after the run.

Run the hosted regression after provisioning the demo responders.

```powershell
python scripts/check-hosted-workflow.py
```

This tests the hosted API through the Vercel site, with separate dispatcher and
responder logins. It uses the two synthetic fire crews, checks which one receives
the offer, follows it to closure and checks the audit actors and release of the
crew. It refuses to dispatch with non-demo responders present. The command without
`--warm-only` creates a synthetic contact profile and incident and retains the
incident's audit history.
