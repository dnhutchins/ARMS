#!/usr/bin/env python3
"""Check the run scheduler and campaign mail against a running demo stack.

Creates a campaign whose run starts today, and then only watches: the scheduler has to
read the scope, open the run and mail the certifiers on its own. The mail is read back
from Mailpit (http://localhost:8025). Closing on the end date is covered by the
integration test, which can move the clock; here the run is closed by hand at the end,
so that round_trip.py can follow on the same stack.

    python3 schedule_check.py        # before round_trip.py, which uses up the bridge's items
"""
import datetime
import json
import os
import re
import time
import urllib.parse
import urllib.request

from round_trip import ARMS, BRIDGE, BRIDGE_FROM_ARMS, CERTIFIERS, PASSWORD, Browser, call, check, jwt, wait_for_arms

MAILPIT = os.environ.get("MAILPIT_URL", "http://localhost:8025")
SMTP_FROM_ARMS = ("mailpit", "1025")


def mailbox(query):
    url = f"{MAILPIT}/api/v1/search?" + urllib.parse.urlencode({"query": query})
    with urllib.request.urlopen(url, timeout=10) as r:
        return json.loads(r.read())["messages"]


def wait_until(what, probe, seconds=90):
    deadline = time.time() + seconds
    while time.time() < deadline:
        result = probe()
        if result:
            return result
        time.sleep(2)
    check(what, False, f"not within {seconds}s")


def main():
    wait_for_arms()
    run_id = str(int(time.time()))
    api = jwt("admin", "ADMIN", "CAMPAIGN_MANAGER")
    base = f"{ARMS}/arms/api/v1"
    outstanding = call("GET", f"{BRIDGE}/sarm/v1/ScopeItems?count=1000")[1]["totalResults"]
    check("bridge has items to attest", outstanding > 0, f"{outstanding}; if 0, run: docker compose down -v")

    admin = Browser("admin", "admin")
    for login, name in CERTIFIERS.items():
        admin.submit("/admin/users/new", "/admin/users", {
            "username": login, "displayName": name, "sarmIdentifier": f"user:{login}",
            "email": f"{login}@example.edu", "password": PASSWORD, "roles": "CERTIFIER"})
    admin.submit("/admin/users/new", "/admin/users", {
        "username": f"manager-{run_id}", "displayName": "Morgan Manager", "email": f"manager-{run_id}@example.edu",
        "password": PASSWORD, "roles": "CAMPAIGN_MANAGER"})

    # An email connector, made with the form an administrator uses.
    mail_name = f"Mailpit {run_id}"
    admin.submit("/connectors/new/email", "/connectors/email", {
        "name": mail_name, "smtpHost": SMTP_FROM_ARMS[0], "smtpPort": SMTP_FROM_ARMS[1],
        "fromAddress": "access-reviews@example.edu", "fromName": "Access Reviews", "status": "ACTIVE",
        "_smtpTls": "on"})  # what a browser sends for the unticked "Require STARTTLS" box: Mailpit has no TLS
    _, listing = admin.get("/connectors")
    match = re.search(r"/connectors/([0-9a-f-]{36})/edit[^<]*(?:<[^>]*>[^<]*)*?" + re.escape(mail_name), listing) \
        or re.search(re.escape(mail_name) + r".*?/connectors/([0-9a-f-]{36})/edit", listing, re.S)
    check("email connector saved", match is not None)
    mail_id = match.group(1)

    status, connector = call("POST", f"{base}/connectors/register", {
        "name": f"SARM bridge (schedule) {run_id}", "baseUrl": BRIDGE_FROM_ARMS,
        "bearerToken": f"arms-demo-{run_id}"}, api)
    check("source registered", status == 201, connector if status != 201 else "")
    name = f"Scheduled review {run_id}"
    status, campaign = call("POST", f"{base}/campaigns", {
        "name": name, "campaignType": "GROUP_ATTESTATION",
        "sarmSourceConnectorId": connector["id"], "emailConnectorId": mail_id}, api)
    check("campaign created with the email connector", status == 201, campaign if status != 201 else "")

    # A run that starts today. Nobody reads the scope or presses "activate".
    today = datetime.date.today()
    status, run = call("POST", f"{base}/campaigns/{campaign['id']}/runs", {
        "interceptBehavior": "ALLOW_DEFERRAL", "startDate": today.isoformat(),
        "endDate": (today + datetime.timedelta(days=14)).isoformat(),
        "reminderIntervalDays": 3, "maxReminders": 2}, api)
    check("run created, pending", status == 201 and run["state"] == "pending", run.get("state"))

    def opened():
        current = call("GET", f"{base}/runs/{run['id']}", token=api)[1]
        return current if current.get("state") == "active" else None
    current = wait_until("the scheduler opens the run on its start date", opened)
    check("the scheduler opened the run on its start date", True)
    check("having read the scope from the source itself", current["totalItems"] == outstanding, current["totalItems"])

    messages = wait_until("launch mail arrives", lambda: (lambda m: m if len(m) >= len(CERTIFIERS) else None)(
        mailbox(f'subject:"{name}"')))
    recipients = sorted(m["To"][0]["Address"] for m in messages)
    check("each certifier got exactly one launch message",
          recipients == sorted(f"{login}@example.edu" for login in CERTIFIERS), recipients)
    time.sleep(12)  # two more scheduler passes
    check("and no second one on later passes", len(mailbox(f'subject:"{name}"')) == len(CERTIFIERS))
    with urllib.request.urlopen(f"{MAILPIT}/api/v1/message/{messages[0]['ID']}", timeout=10) as r:
        message = json.loads(r.read())
    check("sent from the connector's address", message["From"]["Address"] == "access-reviews@example.edu")
    check("says how many items and by when", "access review" in message["Text"] and "Please decide by" in message["Text"],
          message["Text"][:200])
    check("has an HTML part too", "<html" in message["HTML"].lower())

    _, page = admin.get(f"/campaigns/{campaign['id']}/runs/{run['id']}")
    check("the run page lists the mail it sent", all(f"{login}@example.edu" in page for login in CERTIFIERS))

    status, closed = call("POST", f"{base}/campaigns/{campaign['id']}/runs/{run['id']}/close", token=api)
    check("run closed by hand, to leave the stack clean", status == 200 and closed["state"] == "closed")
    print("\nThe scheduler opened the run and the launch mail was delivered.")


if __name__ == "__main__":
    main()
