#!/usr/bin/env python3
"""Drive a full SARM round-trip through a running demo stack and check each step.

Uses only the standard library. Certifier steps go through the real web forms, setup goes
through the REST API, and results are checked on the bridge as well as in ARMS. The bridge
does not re-list decided items, so run `docker compose down -v` before a second pass.
"""
import base64
import hashlib
import hmac
import html.parser
import http.cookiejar
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

ARMS = os.environ.get("ARMS_URL", "http://localhost:8080")
BRIDGE = os.environ.get("BRIDGE_URL", "http://localhost:8090")            # as seen from here
BRIDGE_FROM_ARMS = os.environ.get("BRIDGE_FROM_ARMS", "http://bridge:8000")  # as seen from ARMS
JWT_SECRET = os.environ.get("ARMS_JWT_SECRET", "demo-jwt-secret-at-least-32-bytes-long")
INTERCEPT_TOKEN = os.environ.get("ARMS_INTERCEPT_TOKEN", "demo-intercept-token")
PASSWORD = "demo-password"
CERTIFIERS = {"dhutchins": "David Hutchins", "kmurphy": "Kellen Murphy", "cgriffin": "Carter R. Griffin"}


def check(label, ok, detail=""):
    print(f"[{'PASS' if ok else 'FAIL'}] {label}" + (f"  ({detail})" if detail else ""))
    if not ok:
        sys.exit(1)


def jwt(subject, *roles):
    def b64(data):
        return base64.urlsafe_b64encode(data).rstrip(b"=")
    now = int(time.time())
    claims = {"sub": subject, "iat": now, "exp": now + 3600, "realm_access": {"roles": roles}}
    signed = b64(b'{"alg":"HS256","typ":"JWT"}') + b"." + b64(json.dumps(claims).encode())
    return (signed + b"." + b64(hmac.new(JWT_SECRET.encode(), signed, hashlib.sha256).digest())).decode()


def call(method, url, body=None, token=None):
    headers = {"Accept": "application/json"}
    if body is not None:
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = json.dumps(body).encode() if body is not None else None
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data, headers, method=method), timeout=30) as r:
            return r.status, json.loads(r.read() or b"null")
    except urllib.error.HTTPError as error:
        raw = error.read()
        try:
            return error.code, json.loads(raw)
        except ValueError:
            return error.code, raw.decode(errors="replace")[:300]


class Forms(html.parser.HTMLParser):
    """Collects each form's action and its input values, repeated names included."""

    def __init__(self, text):
        super().__init__()
        self.forms = []
        self.feed(text)

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag == "form":
            self.forms.append({"action": a.get("action", ""), "inputs": []})
        elif tag == "input" and self.forms and a.get("name"):
            self.forms[-1]["inputs"].append((a["name"], a.get("value", "")))

    handle_startendtag = handle_starttag


class Browser:
    """A logged-in web session that submits forms with their CSRF tokens."""

    def __init__(self, username, password):
        self.http = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        _, page = self.submit("/login", "/login", {"username": username, "password": password})
        if 'name="password"' in page:
            raise SystemExit(f"[FAIL] could not log in as {username}")

    def get(self, path):
        try:
            with self.http.open(ARMS + path, timeout=30) as r:
                return r.status, r.read().decode()
        except urllib.error.HTTPError as error:
            return error.code, error.read().decode(errors="replace")

    def submit(self, page_path, action, fields, form=None):
        if form is None:
            _, page = self.get(page_path)
            form = next(f for f in Forms(page).forms if f["action"].split(";")[0] == action)
        data = [(k, v) for k, v in form["inputs"] if k == "_csrf"]
        for key, value in fields.items():
            data += [(key, v) for v in value] if isinstance(value, list) else [(key, value)]
        try:
            with self.http.open(ARMS + action, urllib.parse.urlencode(data).encode(), timeout=60) as r:
                return r.status, r.read().decode()
        except urllib.error.HTTPError as error:
            return error.code, error.read().decode(errors="replace")


def intercept(subject, token=INTERCEPT_TOKEN):
    return call("GET", f"{ARMS}/sarm/v1/Intercept/check?subject={subject}", token=token)


def wait_for_arms():
    for _ in range(60):
        try:
            if call("GET", f"{ARMS}/actuator/health")[0] == 200:
                return
        except OSError:
            pass
        time.sleep(2)
    check("ARMS is up", False)


def main():
    wait_for_arms()
    run_id = str(int(time.time()))
    api = jwt("admin", "ADMIN", "CAMPAIGN_MANAGER")
    base = f"{ARMS}/arms/api/v1"
    outstanding = call("GET", f"{BRIDGE}/sarm/v1/ScopeItems?count=1000")[1]["totalResults"]
    check("bridge has items to attest", outstanding > 0, f"{outstanding}; if 0, run: docker compose down -v")

    # 1. People, mapped to the identifiers the source uses for them
    admin = Browser("admin", "admin")
    for login, name in CERTIFIERS.items():
        admin.submit("/admin/users/new", "/admin/users", {
            "username": login, "displayName": name, "sarmIdentifier": f"user:{login}",
            "password": PASSWORD, "roles": "CERTIFIER"})
    _, users = admin.get("/admin/users")
    check("certifiers exist", all(login in users for login in CERTIFIERS))

    # 2. Capability exchange and scope discovery
    status, connector = call("POST", f"{base}/connectors/register", {
        "name": f"SARM bridge {run_id}", "baseUrl": BRIDGE_FROM_ARMS, "bearerToken": f"arms-demo-{run_id}"}, api)
    check("capability exchange (§4.7)", status == 201, connector if status != 201 else "")
    check("source offers async, having been given a return channel",
          (connector.get("config") or {}).get("supportsAsync") is True)
    check("no secret in the connector response",
          not {"bearerToken", "eventTokenHash", "credentials"} & connector.keys())
    status, campaign = call("POST", f"{base}/campaigns", {
        "name": f"Demo review {run_id}", "campaignType": "GROUP_ATTESTATION",
        "sarmSourceConnectorId": connector["id"]}, api)
    check("campaign created", status == 201, campaign if status != 201 else "")
    status, synced = call("POST", f"{base}/campaigns/{campaign['id']}/sync", token=api)
    check("scope discovery (§4.1)", status == 200 and synced["items"] == outstanding, synced)
    check("no interception before the run starts", intercept("dhutchins")[1].get("action") == "none")

    # 3. Run
    status, run = call("POST", f"{base}/campaigns/{campaign['id']}/runs",
                       {"interceptBehavior": "REQUIRE_COMPLETION"}, api)
    check("run created", status == 201, run if status != 201 else "")
    status, run = call("POST", f"{base}/campaigns/{campaign['id']}/runs/{run['id']}/activate", token=api)
    check("run activated", status == 200 and run["totalItems"] == outstanding, run if status != 200 else "")

    # 4. Intercept
    check("intercept refuses an unknown caller (§11.3)", intercept("dhutchins", None)[0] == 401)
    verdict = intercept("cgriffin")[1]
    check("intercept requires the certifier to act (§6)", verdict.get("action") == "redirect_required", verdict)
    check("intercept ignores the people under review", intercept("jdoe")[1].get("action") == "none")

    # 5. Decisions through the real pages
    decided = 0
    for login in CERTIFIERS:
        browser = Browser(login, PASSWORD)
        status, page = browser.get("/attest")
        check(f"{login}: item list renders", status == 200 and "Review" in page)
        while True:
            status, page = browser.get("/attest/bulk")
            check(f"{login}: bulk page renders", status == 200)
            form = next((f for f in Forms(page).forms if f["action"] == "/attest/bulk"), None)
            if form is None:
                break
            ids = [v for k, v in form["inputs"] if k == "itemIds"]
            _, result = browser.submit(None, "/attest/bulk", {"itemIds": ids, "decision": "keep_membership"}, form)
            check(f"{login}: bulk decision recorded", f"Recorded {len(ids)} decision" in result, f"{len(ids)} items")
            decided += len(ids)
        check(f"{login}: may not open campaign management", browser.get("/campaigns")[0] == 403)
    check("every item decided", decided == outstanding, f"{decided}/{outstanding}")

    # 6. Both sides agree
    left = call("GET", f"{BRIDGE}/sarm/v1/ScopeItems?count=1000")[1]["totalResults"]
    check("source has nothing outstanding (§5)", left == 0, f"{left} left")
    for login in CERTIFIERS:
        check(f"intercept clears for {login}", intercept(login)[1].get("action") == "none")
    status, report = call("GET", f"{base}/runs/{run['id']}/report", token=api)
    check("run counts the decisions", report.get("decidedItems") == outstanding, report.get("decidedItems"))

    # 7. Asynchronous completion
    statuses = []
    for _ in range(45):
        page = call("GET", f"{base}/campaigns/{campaign['id']}/dispatches", token=api)[1]
        statuses = [d["status"] for d in page["content"]]
        if statuses and set(statuses) == {"confirmed"}:
            break
        time.sleep(1)
    check("source confirmed every decision (§5.4)",
          len(statuses) == outstanding and set(statuses) == {"confirmed"},
          {s: statuses.count(s) for s in set(statuses)})

    # 8. Evidence: an auditor finds each certifier's decisions in the audit log
    for login in CERTIFIERS:
        status, page = admin.get(f"/admin/audit?actorId={login}&size=200")
        rows = page.count(f"<td>{login}</td>")
        check(f"audit log shows {login}'s decisions", status == 200 and rows > 0 and "ScopeItem:" in page,
              f"{rows} entries")
    print("\nRound-trip complete.")


if __name__ == "__main__":
    main()
