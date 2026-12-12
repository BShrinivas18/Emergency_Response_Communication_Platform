# Test the emergency response platform in GitHub Codespaces

Open the branch's Codespace and select **Ports → 4200 → Open in Browser**. The private preview uses your GitHub session. Angular, the five backend services and PostgreSQL run in the same Codespace. Browser API calls use the preview's `/api/` path. [Service flow and low-level design](../README.md)

The dev container runs `bash scripts/codespace-start.sh` on start. Run the same command at the repository root to resume an existing workspace or retry startup. The first build installs the locked Node dependencies, builds all Java services with Java 21 and prepares PostgreSQL 17 with PostGIS, pgvector and pg_trgm. Subsequent starts reuse the artifacts for the same commit. Build and service logs are under `.local-run/codespace/`. Open the preview after the startup script prints `Ready`.

The launcher starts five Java processes with explicit loopback routes. The gateway listens on 8888, Intake on 8080, Dispatch and Location on 8081, Victim and the legacy contact profiles on 8082, and Audit on 8084. The browser uses the forwarded frontend port 4200. Existing databases and the PostgreSQL volume keep their original names.

## Manual walkthrough

Run `python3 scripts/seed-demo-responders.py` once in the running Codespace. This creates six synthetic responders and the verified place **Training Square, Bengaluru (demo)**. Running it again preserves existing credentials. Sign in as `local-admin` using the value after the equals sign printed by:

```sh
grep '^ERCP_LOCAL_ADMIN_PASSWORD=' .local-run/codespace/secrets.env
```

For a responder, change the login in the command below to the unit you want. Run it only in your private terminal. After an admin resets a demo account, use the replacement shown by the directory.

```sh
python3 -c "import json; print(json.load(open('.local-run/codespace/demo-responders.json'))['demo-engine-01']['password'])"
```

| Capability | Demo login |
| --- | --- |
| Fire | `demo-engine-01`, `demo-engine-02` |
| Medical | `demo-medic-01` |
| Rescue | `demo-rescue-01` |
| Hazardous materials | `demo-hazmat-01` |
| Police | `demo-patrol-01` |

1. Open the public landing page and the detailed report form. The browser requests device location on opening. To use the synthetic site, type **Training Square**, search, choose the demo place, select **Fire**, and submit. Keep the reference. A typed address without a confirmed point goes to staff for location review.
2. In the admin tab open **Incident board**, choose that reference, review the capability and priority, request one firefighter, enter a reason, and apply the triage action. The board shows **Awaiting acknowledgement**. The nearest eligible demo firefighter starts at Training Square. The two engine profiles can also test a two-unit request.
3. In a separate browser tab visit `/login` and sign in as the unit listed on the board. If an engine last confirmed its location over 12 hours ago, open its dashboard and choose **Confirm current response point**, then retry waiting requests on the board. Use **Accept assignment**, **Mark en route**, and **Mark on scene** in order. As admin, **Resolve incident** and then **Close incident**, entering a reason for each.
4. To test fallback, create another fire report and decline its offer with a reason, or leave it unanswered for two minutes. Inspect the other engine’s dashboard, the dispatcher notifications, and **Case history**. If all qualified crews are busy or have declined, the request waits for an eligible crew. Cancel unused test incidents with a reason to release their units.
5. Under **Responder directory**, create or edit a profile, create a sign-in, preview the responder dashboard, reset its password, or archive an idle profile. **Reset password** displays a replacement once and invalidates previous sessions. Archive retains the audit history. The admin preview keeps your admin session and supports inspection only.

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
