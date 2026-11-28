# Test the emergency response platform in GitHub Codespaces

Open the branch's Codespace and select **Ports → 4200 → Open in Browser**. The private preview uses your GitHub session. The Angular application, API gateway, service registry, six domain services and PostgreSQL run in the same Codespace. Browser API calls use the preview's `/api/` path.

The dev container runs `bash scripts/codespace-start.sh` on start. Run the same command at the repository root to resume an existing workspace or retry startup. The first build installs the locked Node dependencies, builds all Java services with Java 21 and prepares PostgreSQL 17 with PostGIS, pgvector and pg_trgm. Subsequent starts reuse the artifacts for the same commit. Build and service logs are under `.local-run/codespace/`. Open the preview after the startup script prints `Ready`.

## Manual walkthrough

1. Open the landing page, choose the detailed incident report and use fictitious test information. Enter a street address or describe a landmark and entrance. The device location button is optional. Submit and keep the incident reference.
2. Visit `/login`. Use `local-admin` and read the generated password in your own Codespace terminal with `grep '^ERCP_LOCAL_ADMIN_PASSWORD=' .local-run/codespace/secrets.env`.
3. Open `/admin/incident-management`. Find the report by its reference and verify its exact written address. A report with a written address only waits for staff to confirm a matching directory place before automatic assignment. Open `/admin/dashboard` for incident totals.
4. For a proximity test, add a verified directory location and eligible, available responders through the application's responder-management workflow. Confirm the place on the pending incident, then inspect the resulting assignment. Open `/responder-dashboard` with the assigned responder's account to check their queue. An empty queue is expected if no responder qualifies.

## Verified address directory

The directory starts empty. It accepts an operator's vetted place names and geographic points. Public report addresses are kept separate. pgvector ranks spelling and wording matches from the directory. PostGIS stores the verified points and computes distances for assignment. A match must be selected by the reporter or confirmed by staff. A free-text report can still be submitted when no directory entry matches.

For an isolated manual test, add a synthetic location in the Codespace terminal:

```sh
docker exec -i ercp-spatial-db psql -v ON_ERROR_STOP=1 -U ercp_dev -d ercp_location <<'SQL'
INSERT INTO verified_places (display_address, point)
VALUES ('Test Library, North Gate', ST_SetSRID(ST_MakePoint(77.00,12.00),4326)::geography)
ON CONFLICT (display_address) DO NOTHING;
SQL
```

Type “Test Library” in the report form to see the match. PostGIS accepts longitude first in this operator import. The report form asks the public only for an address, a landmark or permission to use their device location.

Stop the Codespace from GitHub when you finish. Stopping preserves the database volume and workspace. The local account password stays in the ignored workspace state.
