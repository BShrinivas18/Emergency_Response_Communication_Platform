"""Exercise the live Vercel, Render and Neon testing deployment using demo crews."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import json
import sys
import time
import uuid
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import HTTPRedirectHandler, Request, build_opener


SITE = "https://ercp-testing.vercel.app"
STATE = Path(__file__).resolve().parents[1] / ".local-run/hosted"


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


http = build_opener(NoRedirect)


def warm_services():
    services = ("gateway", "incident", "responder", "victim", "log")

    def wait_for_health(service):
        # An idle Free instance can take several minutes to serve its first request.
        url = f"https://ercp-{service}.onrender.com/actuator/health"
        deadline = time.monotonic() + 300
        while (remaining := deadline - time.monotonic()) > 0:
            try:
                request = Request(url, headers={"Accept": "application/json"})
                with build_opener(NoRedirect).open(request, timeout=min(45, remaining)) as response:
                    if json.load(response).get("status") == "UP":
                        print(f"UP {'audit' if service == 'log' else service}", flush=True)
                        return
            except HTTPError as error:
                if error.code not in (429, 502, 503, 504):
                    raise
            except (OSError, ValueError):
                pass
            time.sleep(max(0, min(5, deadline - time.monotonic())))
        raise RuntimeError(f"{service} did not become healthy within five minutes")

    with ThreadPoolExecutor(max_workers=len(services)) as workers:
        list(workers.map(wait_for_health, services))


def check(condition, message):
    if not condition:
        raise RuntimeError(message)


def api(path, token=None, body=None, expect=200, method=None, key=None, form=None):
    headers = {"Accept": "application/json"}
    if key:
        headers["Idempotency-Key"] = key
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None
    if form is not None:
        headers["Content-Type"] = "application/x-www-form-urlencoded"
        data = urlencode(form).encode()
    elif body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode()
    request = Request(SITE + "/api" + path, headers=headers, method=method, data=data)
    try:
        response = http.open(request, timeout=100)
    except HTTPError as error:
        response = error
    with response:
        status = response.getcode()
        check(status == expect, f"{request.get_method()} {path}: expected HTTP {expect}, got {status}")
        raw = response.read()
        return json.loads(raw) if raw and status < 400 else None


def login(name, password):
    return api("/login", body={"username": name, "password": password})["jwtToken"]


def run():
    check(api("/actuator/health")["status"] == "UP", "Gateway health is not UP")
    api("/incidents/board", expect=401)
    print("PASS: gateway ready; anonymous dispatch-board access rejected.")
    secrets = json.loads((STATE / "secrets.json").read_text(encoding="utf-8-sig"))
    fixtures = json.loads((STATE / "demo-responders.json").read_text(encoding="utf-8-sig"))
    admin = login(secrets["ERCP_BOOTSTRAP_ADMIN_USERNAME"], secrets["ERCP_BOOTSTRAP_ADMIN_PASSWORD"])
    crew = api("/responders", admin)
    demo_ids = {r["responderId"] for r in fixtures.values() if r.get("ready")}
    check(all(r["responderId"] in demo_ids for r in crew), "Non-demo crew present; drill stopped")
    engines = ["demo-engine-01", "demo-engine-02"]
    # A real comparison needs both known, available, qualified fixtures.
    matches = {}
    for i, name in enumerate(engines):
        ident = fixtures[name]["responderId"]
        r = next(r for r in crew if r["responderId"] == ident)
        check(name in (r["name"], r["loginName"]) and r["status"] == "AVAILABLE" and not r["incidentId"],
              f"{name} is busy or does not match the fixture")
        staff = login(name, fixtures[name]["password"])
        lat, lon = [(12.972, 77.595), (12.978, 77.599)][i]
        api(f"/responders/{ident}/position", staff, {"latitude": lat, "longitude": lon})
        matches[name] = ident, staff
    api("/responders/dispatch/cases", matches[engines[0]][1], expect=403)
    form = {"name": "Hosted drill profile", "contactInfo": "Synthetic", "role": "RESPONDER"}
    api("/user/create", form=form, expect=401)
    api("/user/create", matches[engines[0]][1], form=form, expect=403)
    profile = api("/user/create", admin, form=form)
    check(profile["userId"] > 0 and profile["name"] == form["name"] and profile["role"] == form["role"],
          "The legacy contact profile was not created")
    print("PASS: admin-only contact profile creation.")
    api("/audit/events", expect=401)
    api("/audit/events", matches[engines[0]][1], expect=403)
    api("/audit/internal/events", admin, [], expect=403)
    places = api("/locations/places?q=Training%20Square")
    place = next(p for p in places if p["address"] == "Training Square, Bengaluru (demo)")
    key = str(uuid.uuid4())
    report = {"type": "FIRE", "victimContact": "Synthetic drill callback", "incidentLocation": {"address": place["address"]}}
    receipt = api("/incidents/create", body=report, key=key, expect=201)
    ident = receipt["incidentId"]
    print(f"Created synthetic incident {ident}.", flush=True)
    case = f"/responders/dispatch/cases/{ident}"

    def action(name, detail, **extra):
        return api(case + "/actions", admin, {"action": name, "revision": detail["incident"]["revision"],
                   "reason": "Synthetic hosted end-to-end drill", **extra})

    try:
        replay = api("/incidents/create", body=report, key=key, expect=201)
        check(replay["incidentId"] == ident, "Retry produced a second incident")
        api("/incidents/create", body={**report, "type": "SOS_REQUEST", "incidentLocation": {"latitude": 12, "longitude": 77}},
            key=key, expect=409)
        print("PASS: replay returned the same receipt and conflicting reuse was rejected.")
        api(f"/incidents/{ident}/verified-place/{place['id']}", admin, method="PUT", expect=204)
        for _ in range(12):
            if any(c["incidentId"] == ident and c["locationId"] > 0 for c in api("/responders/dispatch/cases", admin)):
                break
            time.sleep(2)
        detail = api(case, admin)
        check(detail["incident"]["stage"] == "TRIAGE_PENDING", "Incident did not reach triage")
        for _ in range(20):
            if api(f"/incidents/{ident}", admin).get("victimContact") == report["victimContact"]:
                break
            time.sleep(2)
        else:
            raise RuntimeError("Synthetic callback did not reach the Victim service")
        detail = action("TRIAGE", detail, capability="FIREFIGHTER", priority="URGENT", count=1)
        who, staff = matches[engines[0]]
        check(detail["incident"]["stage"] == "ASSIGNMENT_OFFERED" and
              len(detail["slots"]) == 1 and detail["slots"][0]["responderId"] == who,
              "Nearest available demo firefighter did not receive the offer")
        print("PASS: verified address, persisted receipt, triage and nearest eligible assignment.")
        for command, stage in [("ACCEPT", "DISPATCHED"), ("EN_ROUTE", "EN_ROUTE"), ("ON_SCENE", "ON_SCENE")]:
            slot = next(s for s in api(f"/responders/{who}/offers", staff) if s["incidentId"] == ident)
            api(f"/responders/{who}/offers/{slot['id']}", staff,
                {"action": command, "version": slot["version"], "reason": "Synthetic drill"})
            detail = api(case, admin)
            check(detail["incident"]["stage"] == stage, f"Expected dispatch stage {stage}")
        detail = action("RESOLVE", detail)
        detail = action("CLOSE", detail)
        final = api(case, admin)
        check(final["incident"]["stage"] == "CLOSED", "Closed case was not persisted")
        actors = {e["actor"] for e in final["events"]}
        check({engines[0], secrets["ERCP_BOOTSTRAP_ADMIN_USERNAME"]} <= actors, "Missing audit actors")
        check(api(f"/responders/{who}", admin)["status"] == "AVAILABLE", "Responder was not released")
        expected = {"REPORT_FILED", "PLACE_VERIFIED", "RECEIVED", "TRIAGE_PENDING", "RESOURCE_REQUESTED", "OFFERED",
                    "ACCEPTED", "EN_ROUTE", "ON_SCENE", "RESOLVED", "CLOSED"}
        for _ in range(30):
            journal = api(f"/audit/events?incidentId={ident}", admin)
            events = journal["events"]
            if expected <= {e["state"] for e in events}:
                break
            time.sleep(2)
        check(expected <= {e["state"] for e in events}, "Audit delivery incomplete")
        check(len(events) == len(final["events"]) + 2, "Missing or duplicate audit entries")
        check(all(e["incidentId"] == ident for e in events), "Audit filter mixed incidents")
        check({engines[0], secrets["ERCP_BOOTSTRAP_ADMIN_USERNAME"]} <= {e["actor"] for e in events},
              "Central journal missing dispatcher or responder identity")
        print(f"PASS: dispatch, closure, crew release and {len(events)} central audit records (case {ident}).")
    except Exception:
        # Retain history and release any reservation created specifically by this drill.
        try:
            current = api(case, admin)
            stage = current["incident"]["stage"]
            if stage == "RESOLVED":
                action("CLOSE", current)
            elif stage not in ("CLOSED", "CANCELLED"):
                action("CANCEL", current)
        except Exception:
            print(f"Inspect synthetic incident {ident} on the admin board before retrying.", file=sys.stderr)
        raise


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--warm-only", action="store_true",
                        help="Wake the five testing services without creating an incident")
    args = parser.parse_args()
    try:
        warm_services()
        if not args.warm_only:
            run()
    except (OSError, KeyError, StopIteration, ValueError, RuntimeError) as error:
        sys.exit(f"Hosted workflow did not pass: {error}")
