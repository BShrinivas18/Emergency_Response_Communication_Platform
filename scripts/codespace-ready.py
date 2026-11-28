"""Check the private preview after Eureka clients have received their registries."""
import json
import os
import sys
from urllib.error import URLError
from urllib.request import Request, urlopen


def request(port, path, payload=None, token=None):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if payload is not None:
        headers["Content-Type"] = "application/json"
    data = json.dumps(payload).encode() if payload is not None else None
    with urlopen(Request(f"http://127.0.0.1:{port}{path}", data=data, headers=headers), timeout=4) as response:
        return json.load(response)


def ready():
    expected = {"api-gateway-server", "incident-service", "responder-service", "victim-service",
                "location-service", "log-service", "user-service"}
    registrations = request(8761, "/eureka/apps")["applications"]["application"]
    up = {app["name"].lower() for app in registrations if any(i["status"] == "UP" for i in app["instance"])}
    if not expected.issubset(up):
        return False
    for port in (8080, 8081):
        health = request(port, "/actuator/health")
        discovery = health["components"]["discoveryComposite"]["components"]["discoveryClient"]
        services = {name.lower() for name in discovery["details"]["services"]}
        if health["status"] != "UP" or not expected.issubset(services):
            return False
    request(4200, "/api/locations/places?q=Readiness")
    login = request(4200, "/api/login", {"username": os.environ["ERCP_LOCAL_ADMIN_USERNAME"],
                                         "password": os.environ["ERCP_LOCAL_ADMIN_PASSWORD"]})
    request(4200, "/api/responders/incident/0", token=login["jwtToken"])
    return True


if __name__ == "__main__":
    try:
        sys.exit(0 if ready() else 1)
    except (URLError, OSError, ValueError, KeyError, TypeError):
        sys.exit(1)
