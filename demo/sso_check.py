#!/usr/bin/env python3
"""Sign in to ARMS through a real identity provider, over both OIDC and SAML.

Sets up a Keycloak realm, registers it in ARMS twice (once per protocol) through the same
forms an administrator uses, then signs in as several people the way a browser would and
checks who gets in, as whom, and with which roles.

Run it inside the compose network, where ARMS and Keycloak have the same names for the
browser as for each other:

    docker compose run --rm sso-check
"""
import html.parser
import http.cookiejar
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

ARMS = "http://arms:8080"
KEYCLOAK = "http://keycloak:8080"
RUN = str(int(time.time()))
REALM = f"arms-sso-{RUN}"
# People are bound to the provider they first sign in through, and each run registers new
# providers, so each run needs people of its own.
NEWHIRE, MANAGER, LINKED, SAMLUSER = (f"{n}-{RUN}" for n in ("newhire", "manager", "linked", "samluser"))
PASSWORD = "demo-password"
SP_CERT = "/saml/sp-cert.pem"


def check(label, ok, detail=""):
    print(f"[{'PASS' if ok else 'FAIL'}] {label}" + (f"  ({detail})" if detail else ""))
    if not ok:
        sys.exit(1)


class Forms(html.parser.HTMLParser):
    def __init__(self, text):
        super().__init__()
        self.forms = []
        self.feed(text)

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag == "form":
            self.forms.append({"action": a.get("action", ""), "inputs": []})
        elif tag == "input" and self.forms and a.get("name"):
            self.forms[-1]["inputs"].append((a["name"], a.get("value") or ""))

    handle_startendtag = handle_starttag


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


class Browser:
    """Cookies, redirects and auto-submitted forms, with the final URL kept."""

    def __init__(self):
        self.http = urllib.request.build_opener(
            NoRedirect, urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.url = None

    def request(self, url, data=None):
        """One request, then every redirect and SAML auto-post form that follows it."""
        for _ in range(20):
            body = urllib.parse.urlencode(data).encode() if data is not None else None
            try:
                with self.http.open(urllib.request.Request(url, body), timeout=60) as r:
                    status, text, location = r.status, r.read().decode(errors="replace"), None
            except urllib.error.HTTPError as error:
                status, text = error.code, error.read().decode(errors="replace")
                location = error.headers.get("Location")
            self.url = url
            if status in (301, 302, 303, 307) and location:
                url, data = urllib.parse.urljoin(url, location), None
                continue
            saml = next((f for f in Forms(text).forms
                         if any(n in ("SAMLRequest", "SAMLResponse") for n, _ in f["inputs"])), None)
            if saml:  # the page a browser would submit by script
                url, data = urllib.parse.urljoin(url, html.unescape(saml["action"])), saml["inputs"]
                continue
            return status, text
        raise SystemExit("[FAIL] too many redirects")

    def get(self, path):
        return self.request(path if path.startswith("http") else ARMS + path)

    def submit(self, page_path, action, fields, method=None):
        """Fill in an ARMS form, sending its CSRF token."""
        _, page = self.get(page_path)
        form = next(f for f in Forms(page).forms if f["action"].split(";")[0] == action)
        data = [(k, v) for k, v in form["inputs"] if k == "_csrf"]
        if method:
            data.append(("_method", method))
        for key, value in fields.items():
            data += [(key, v) for v in value] if isinstance(value, list) else [(key, value)]
        return self.request(ARMS + action, data)

    def arms_login(self, username, password):
        self.submit("/login", "/login", {"username": username, "password": password})
        check(f"{username}: local sign-in", "/login" not in self.url, self.url)
        return self

    def sso_login(self, start_path, username, target="/attest"):
        """Ask for a page, get sent to the login page, pick the provider, sign in there."""
        self.get(target)
        status, page = self.get(start_path)
        form = next((f for f in Forms(page).forms if any(n == "password" for n, _ in f["inputs"])), None)
        if form is None:
            raise SystemExit(f"[FAIL] expected Keycloak's login form at {self.url} ({status})\n{page[:400]}")
        result = self.request(html.unescape(form["action"]), {"username": username, "password": PASSWORD})
        self.url = self.url.removesuffix("?continue")  # Spring's marker for "resumed after login"
        return result


def keycloak(method, path, body=None, token=None, form=None):
    data = urllib.parse.urlencode(form).encode() if form else (json.dumps(body).encode() if body is not None else None)
    headers = {} if form else {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    request = urllib.request.Request(KEYCLOAK + path, data, headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=30) as r:
            raw = r.read()
            return r.status, (json.loads(raw) if raw else None), r.headers
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode(errors="replace")[:400], error.headers


def created_id(result):
    status, body, headers = result
    if status != 201:
        raise SystemExit(f"[FAIL] Keycloak answered {status}: {body}")
    return headers["Location"].rsplit("/", 1)[1]


def wait_for(url, what):
    for _ in range(120):
        try:
            with urllib.request.urlopen(url, timeout=5) as r:
                if r.status == 200:
                    return
        except OSError:
            pass
        time.sleep(2)
    check(f"{what} is up", False)


def set_up_keycloak():
    """A realm with a group that grants a role, and people in and out of it."""
    token = keycloak("POST", "/realms/master/protocol/openid-connect/token", form={
        "grant_type": "password", "client_id": "admin-cli", "username": "admin", "password": "admin"})[1]["access_token"]
    created_id(keycloak("POST", "/admin/realms", {"realm": REALM, "enabled": True}, token))
    realm = f"/admin/realms/{REALM}"
    group = created_id(keycloak("POST", f"{realm}/groups", {"name": "arms-managers"}, token))
    people = {  # username: in the managers group?
        NEWHIRE: False, MANAGER: True, LINKED: False, SAMLUSER: True, "admin": False}
    for username, manager in people.items():
        user = created_id(keycloak("POST", f"{realm}/users", {
            "username": username, "enabled": True, "emailVerified": True,
            "email": f"{username}@example.edu", "firstName": username.title(), "lastName": "Demo",
            "credentials": [{"type": "password", "value": PASSWORD, "temporary": False}]}, token))
        if manager:
            keycloak("PUT", f"{realm}/users/{user}/groups/{group}", token=token)
    created_id(keycloak("POST", f"{realm}/clients", {
        "clientId": "arms", "protocol": "openid-connect", "publicClient": False, "secret": "demo-oidc-secret",
        "standardFlowEnabled": True, "redirectUris": [f"{ARMS}/login/oauth2/code/*"],
        "protocolMappers": [{"name": "groups", "protocol": "openid-connect",
                             "protocolMapper": "oidc-group-membership-mapper",
                             "config": {"claim.name": "groups", "full.path": "false", "id.token.claim": "true",
                                        "userinfo.token.claim": "true", "access.token.claim": "true"}}]}, token))
    return token, realm


def add_saml_client(token, realm, connector_id):
    """Register ARMS with Keycloak the strict way: signed requests, encrypted assertions."""
    certificate = "".join(line for line in open(SP_CERT).read().splitlines() if "CERTIFICATE" not in line)
    created_id(keycloak("POST", f"{realm}/clients", {
        "clientId": f"{ARMS}/saml2/service-provider-metadata/{connector_id}", "protocol": "saml",
        "redirectUris": [f"{ARMS}/login/saml2/sso/{connector_id}"],
        "attributes": {
            "saml_assertion_consumer_url_post": f"{ARMS}/login/saml2/sso/{connector_id}",
            "saml.assertion.signature": "true", "saml.server.signature": "true",
            "saml.client.signature": "true", "saml.signing.certificate": certificate,
            "saml.encrypt": "true", "saml.encryption.certificate": certificate,
            "saml_name_id_format": "username", "saml_force_name_id_format": "true"},
        "protocolMappers": [
            {"name": "email", "protocol": "saml", "protocolMapper": "saml-user-property-mapper",
             "config": {"user.attribute": "email", "attribute.name": "email",
                        "attribute.nameformat": "Basic"}},
            {"name": "groups", "protocol": "saml", "protocolMapper": "saml-group-membership-mapper",
             "config": {"attribute.name": "groups", "attribute.nameformat": "Basic",
                        "single": "true", "full.path": "false"}}]}, token))


def add_connector(admin, fields):
    """Create an auth-source connector through the admin form; returns its id."""
    common = {"status": "ACTIVE", "autoProvision": "true", "defaultRoles": "CERTIFIER",
              "emailAttribute": "email", "rolesAttribute": "groups",
              "roleMapping": "arms-managers = CAMPAIGN_MANAGER"}
    admin.submit("/connectors/new/auth-source", "/connectors/auth-source", {**common, **fields})
    match = re.search(r"/connectors/([0-9a-f-]{36})/edit", admin.url)
    check(f"connector '{fields['name']}' saved", match is not None, admin.url)
    return match.group(1)


def main():
    wait_for(f"{ARMS}/actuator/health", "ARMS")
    wait_for(f"{KEYCLOAK}/realms/master", "Keycloak")
    token, realm = set_up_keycloak()
    issuer = f"{KEYCLOAK}/realms/{REALM}"

    admin = Browser().arms_login("admin", "admin")
    oidc = add_connector(admin, {
        "name": f"Keycloak OIDC {REALM}", "subType": "OIDC", "providerName": f"Demo OIDC {RUN}",
        "issuer": issuer, "clientId": "arms", "clientSecretEncrypted": "demo-oidc-secret",
        "displayNameAttribute": "name", "sarmIdentifierTemplate": "user:{username}"})
    saml = add_connector(admin, {
        "name": f"Keycloak SAML {REALM}", "subType": "SAML2", "providerName": f"Demo SAML {RUN}",
        "metadataUrl": f"{issuer}/protocol/saml/descriptor"})
    add_saml_client(token, realm, saml)

    _, edit = admin.get(f"/connectors/{oidc}/edit")
    check("edit page shows the redirect URI to register", f"{ARMS}/login/oauth2/code/{oidc}" in edit)
    check("edit page does not send the client secret back", "demo-oidc-secret" not in edit)
    status, metadata = Browser().get(f"/saml2/service-provider-metadata/{saml}")
    check("SAML metadata is public and carries ARMS's certificate",
          status == 200 and "X509Certificate" in metadata and f"/login/saml2/sso/{saml}" in metadata)
    _, login = Browser().get("/login")
    check("login page offers both providers", f"Demo OIDC {RUN}" in login and f"Demo SAML {RUN}" in login)

    # A local account that is not an administrator is linked at its first sign-in.
    admin.submit("/admin/users/new", "/admin/users", {
        "username": LINKED, "displayName": "Linked Later", "password": PASSWORD, "roles": "AUDITOR"})

    oidc_start, saml_start = f"/oauth2/authorization/{oidc}", f"/saml2/authenticate/{saml}"

    # --- OIDC ---
    newhire = Browser()
    status, page = newhire.sso_login(oidc_start, NEWHIRE)
    check("OIDC: a new person is signed in and lands on the page they asked for",
          status == 200 and newhire.url == f"{ARMS}/attest", f"{status} {newhire.url}")
    check("OIDC: a new person is a certifier only", newhire.get("/campaigns")[0] == 403)

    manager = Browser()
    manager.sso_login(oidc_start, MANAGER)
    check("OIDC: the provider's group grants campaign manager", manager.get("/campaigns")[0] == 200)
    check("OIDC: but not administrator", manager.get("/admin/users")[0] == 403)

    linked = Browser()
    linked.sso_login(oidc_start, LINKED)
    check("OIDC: an existing local account is linked", linked.url == f"{ARMS}/attest", linked.url)
    check("OIDC: with roles now decided by the provider (auditor role dropped)", linked.get("/admin/audit")[0] == 403)

    intruder = Browser()
    intruder.sso_login(oidc_start, "admin")
    check("OIDC: a provider cannot sign in as the local administrator",
          intruder.url.endswith("/login?sso=admin_not_linked"), intruder.url)
    check("OIDC: and is left with no session", "/login" in (intruder.get("/dashboard"), intruder.url)[1])

    # --- SAML ---
    samluser = Browser()
    status, page = samluser.sso_login(saml_start, SAMLUSER)
    check("SAML: signed request accepted, encrypted assertion read, person signed in",
          status == 200 and samluser.url == f"{ARMS}/attest", f"{status} {samluser.url}")
    check("SAML: the provider's group grants campaign manager", samluser.get("/campaigns")[0] == 200)

    crossed = Browser()
    crossed.sso_login(saml_start, NEWHIRE)
    check("SAML: an account that belongs to the OIDC provider is refused",
          crossed.url.endswith("/login?sso=other_provider"), crossed.url)

    # --- what ARMS recorded ---
    _, users = admin.get(f"/admin/users?size=200&search={RUN}")
    for username in (NEWHIRE, MANAGER, SAMLUSER):
        check(f"{username} has an account with the provider's email address",
              username in users and f"{username}@example.edu" in users)
    _, audit = admin.get(f"/admin/audit?actorId={NEWHIRE}&size=50")
    check("account creation is in the audit log", NEWHIRE in audit and "User" in audit)

    # --- switching a provider off ---
    admin.submit(f"/connectors/{saml}/edit", f"/connectors/auth-source/{saml}", {
        "name": f"Keycloak SAML {REALM}", "subType": "SAML2", "providerName": f"Demo SAML {RUN}",
        "metadataUrl": f"{issuer}/protocol/saml/descriptor", "status": "INACTIVE",
        "defaultRoles": "CERTIFIER"}, method="put")
    _, login = Browser().get("/login")
    check("an inactive provider is no longer offered",
          f"Demo SAML {RUN}" not in login and f"Demo OIDC {RUN}" in login)
    refused = Browser()
    status, _ = refused.get(saml_start)
    check("and cannot be used by going to its address directly", "SAMLRequest" not in refused.url and status >= 400,
          f"{status} {refused.url}")

    print("\nSingle sign-on works over OIDC and SAML.")


if __name__ == "__main__":
    main()
