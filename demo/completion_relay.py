#!/usr/bin/env python3
"""Deliver remediation.confirmed events on behalf of the SARM bridge (SARM §5.4, §7).

The toolkit bridge accepts decisions with 202 and stores each Attestation Engine's return
channel, but never sends the completion event. This reads the bridge's SQLite file, without
changing it, and posts one event per recorded decision. Delivery is at-least-once: the event
id is derived from the decision id, so a restart resends and the receiver deduplicates.

Limit: the bridge does not record which engine sent a decision, so events go to every stored
return channel. That is right for a demo with one engine and wrong for more than one.

    completion_relay.py BRIDGE_SQLITE [--once]
"""
import json
import sqlite3
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone


def rows(path, sql):
    connection = sqlite3.connect(f"file:{path}?mode=ro", uri=True, timeout=5)
    try:
        return connection.execute(sql).fetchall()
    finally:
        connection.close()


def deliver(channel, decision_id, scope_item_id):
    event = {
        "schemas": ["urn:ietf:params:sarm:api:messages:1.0:Event"],
        "id": f"evt-{decision_id}",
        "type": "remediation.confirmed",
        "occurredAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "source": "urn:sarm-ss-bridge:demo",
        "data": {"decisionId": decision_id, "scopeItemId": scope_item_id},
    }
    headers = {"Content-Type": "application/json"}
    authorization = channel.get("authorization") or {}
    if authorization.get("token"):
        headers["Authorization"] = f"{authorization.get('scheme', 'Bearer')} {authorization['token']}"
    request = urllib.request.Request(channel["url"], json.dumps(event).encode(), headers, method="POST")
    with urllib.request.urlopen(request, timeout=10) as response:
        return response.status


def pass_once(path, sent):
    channels = [json.loads(c) for (c,) in rows(path, "SELECT return_channel FROM return_channels")]
    for decision_id, scope_item_id in rows(path, "SELECT id, scope_item_id FROM decisions"):
        for channel in channels:
            # The token is part of the key: one engine can register twice, giving two
            # channels with the same address, and each must get the event.
            key = (channel["url"], (channel.get("authorization") or {}).get("token"), decision_id)
            if key in sent:
                continue
            try:
                status = deliver(channel, decision_id, scope_item_id)
                sent.add(key)
                print(f"{scope_item_id}: delivered ({status})")
            except (urllib.error.URLError, OSError) as error:
                print(f"{scope_item_id}: not delivered, will retry: {error}")


def main():
    path, once, sent = sys.argv[1], "--once" in sys.argv[2:], set()
    while True:
        try:
            pass_once(path, sent)
        except sqlite3.OperationalError as error:
            print(f"bridge database not ready: {error}")
        if once:
            return
        time.sleep(2)


if __name__ == "__main__":
    main()
