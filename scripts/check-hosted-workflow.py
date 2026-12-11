"""Exercise the live Vercel → Render → Neon testing deployment using demo crews."""
import json
import sys
import time
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import HTTPRedirectHandler, Request, build_opener


SITE = "https://ercp-testing.vercel.app"
STATE = Path(__file__).resolve().parents[1] / ".local-run/hosted"


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


http = build_opener(NoRedirect)


def check(condition, message):
    if not condition:
        raise RuntimeError(message)


def api(path, token=None, body=None, expect=200):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if body is not None:
        headers["Content-Type"] = "application/json"
    request = Request(SITE + "/api" + path, headers=headers,
                      data=json.dumps(body).encode() if body is not None else None)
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
    places = api("/locations/places?q=Training%20Square")
    place = next(p for p in places if p["address"] == "Training Square, Bengaluru (demo)")
    receipt = api("/incidents/create", body={"type": "FIRE", "incidentLocation": {
        "address": place["address"], "latitude": place["latitude"], "longitude": place["longitude"]}}, expect=201)
    ident = receipt["incidentId"]
    print(f"Created synthetic incident {ident}; writes are never automatically retried.", flush=True)
    case = f"/responders/dispatch/cases/{ident}"

    def action(name, detail, **extra):
        return api(case + "/actions", admin, {"action": name, "revision": detail["incident"]["revision"],
                   "reason": "Synthetic hosted end-to-end drill", **extra})

    try:
        for _ in range(12):
            if any(c["incidentId"] == ident for c in api("/responders/dispatch/cases", admin)):
                break
            time.sleep(2)
        detail = api(case, admin)
        check(detail["incident"]["stage"] == "TRIAGE_PENDING", "Incident did not reach triage")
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
        print(f"PASS: acceptance, travel, arrival, resolution, closure, audit and crew release (case {ident}).")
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
    try:
        run()
    except (OSError, KeyError, StopIteration, ValueError, RuntimeError) as error:
        sys.exit(f"Hosted workflow did not pass: {error}")
