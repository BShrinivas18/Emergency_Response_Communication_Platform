"""Provision synthetic crews in a private Codespace or the hosted testing environment."""
import argparse
import json
import os
from pathlib import Path
import secrets
import subprocess
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from urllib.parse import quote
from datetime import date

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--hosted", action="store_true", help="Use .local-run/hosted secrets; the Neon landmark is already provisioned")
parser.add_argument("--api-url", help="Hosted HTTPS API base, including /api when using Vercel")
args = parser.parse_args()
if args.hosted and (not args.api_url or not args.api_url.startswith("https://")):
    parser.error("--hosted requires --api-url https://your-testing-site/api")
if args.api_url and not args.hosted:
    parser.error("--api-url requires --hosted so local credentials are not sent to another environment")
state = Path(__file__).resolve().parents[1] / (".local-run/hosted" if args.hosted else ".local-run/codespace")
os.umask(0o077)
lock = (state / "demo-seed.lock").open("a")
if os.name == "nt":
    import msvcrt
    lock.write("0")
    lock.flush()
    lock.seek(0)
    msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
else:
    import fcntl
    fcntl.flock(lock, fcntl.LOCK_EX)
config = (json.loads((state/"secrets.json").read_text(encoding="utf-8-sig")) if args.hosted else
          dict(line.split("=",1) for line in (state/"secrets.env").read_text().splitlines()))
target = state / "demo-responders.json"
accounts = json.loads(target.read_text()) if target.exists() else {}
base = args.api_url.rstrip("/") if args.hosted else "http://127.0.0.1:4200/api"

def api(path, body=None, token=None):
    headers = {"Content-Type":"application/json"}
    if token:
        headers["Authorization"] = "Bearer "+token
    with urlopen(Request(base+path,data=json.dumps(body).encode() if body is not None else None,headers=headers),timeout=20) as response:
        raw=response.read()
        return json.loads(raw) if raw else None

def persist():
    tmp=target.with_suffix(".tmp")
    tmp.write_text(json.dumps(accounts,indent=2)+"\n")
    tmp.replace(target)

username_key = "ERCP_BOOTSTRAP_ADMIN_USERNAME" if args.hosted else "ERCP_LOCAL_ADMIN_USERNAME"
password_key = "ERCP_BOOTSTRAP_ADMIN_PASSWORD" if args.hosted else "ERCP_LOCAL_ADMIN_PASSWORD"
admin = api("/login",{"username":config.get(username_key,"local-admin"),"password":config[password_key]})["jwtToken"]
if not args.hosted:
    subprocess.run(["docker","exec","-i","ercp-spatial-db","psql","-v","ON_ERROR_STOP=1","-U","ercp_dev","-d","ercp_location"],
        input=b"INSERT INTO verified_places(display_address,point) VALUES ('Training Square, Bengaluru (demo)',ST_SetSRID(ST_MakePoint(77.5946,12.9716),4326)::geography) ON CONFLICT(display_address) DO NOTHING;",check=True)
for unit, role, lat, lon in [
    ("engine-01","FIREFIGHTER",12.972,77.595),("engine-02","FIREFIGHTER",12.978,77.599),
    ("medic-01","PARAMEDIC",12.973,77.596),("rescue-01","RESCUE_TEAM",12.968,77.591),
    ("hazmat-01","HAZMAT_SPECIALIST",12.969,77.598),("patrol-01","POLICE_OFFICER",12.975,77.597)]:
    username="demo-"+unit
    record=accounts.get(username)
    if record and record.get("ready"):
        continue
    if record is None:
        crew=api("/responders",token=admin)
        if any(username in (r.get("name"),r.get("loginName")) for r in crew):
            raise RuntimeError("Existing responder owns demo name "+username)
        record=accounts[username]={"password":secrets.token_urlsafe(24),"role":role,"ready":False}
        persist()
    crew=api("/responders",token=admin)
    person=next((r for r in crew if username in (r.get("name"),r.get("loginName"))),None)
    if person is None:
        station="Training Square · "+unit
        point=api("/locations/coordinates?latitude="+str(lat)+"&longitude="+str(lon),token=admin)
        if not point: point=api("/locations",{"latitude":lat,"longitude":lon,"address":station},admin)
        person=api("/responders/create",{"responderId":0,"name":username,"loginName":username,"stationLocation":station,"locationId":point["locationId"],"type":role,"qualifiedUntil":str(date(date.today().year+2,12,31))},admin)
    try:
        api("/register",{"username":username,"role":"RESPONDER","password":record["password"]},admin)
    except HTTPError as error:
        if error.code != 409: raise
    api("/login",{"username":username,"password":record["password"]})
    record.update(ready=True,responderId=person["responderId"])
    persist()
print("Six demo logins available in",target)
