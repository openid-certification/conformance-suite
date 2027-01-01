#!/usr/bin/env python3
"""
E2E security tests for the conformance suite's authentication and authorization.

Runs against a live server in non-dev mode (no DummyUserFilter) with API token
authentication. Tests cover:
- Share link (private link) access control for plan sharing
- Share link access control for test-level sharing
- Share-link users keep access to ?public=true endpoints (e.g. /api/ui/spec_links,
  which the shared log-detail page fetches to render spec-reference links)
- Share-link JWT used directly as Authorization: Bearer on the API chain
- Unauthenticated access rejection
- Public access to published plans
- Plan deletion: cross-user rejection, the EVENT_LOG delete cascade, and
  that deleting a plan stops any still-running module (no re-orphaning)
- Cross-user isolation for a second full user (info/plan/log/runner/token)
- Certification package: owner success, immutable-plan rules, and that
  unauthenticated / another user cannot prepare a package
- Public list/export endpoints return only published results
- Runner running-list, start, and cancel, /lastconfig, and plan metadata
- API token lifecycle, and that an expired API token is rejected with 401
- Playwright traces (GET /log/{id}/traces and /log/{id}/traces/{visit}): owner (or admin)
  only — never public, not even for a published test, and not via share links

Not yet covered (the exposed API surface these do NOT touch):
- POST /token (creating a new token; only listing/deleting is covered)
- POST /log/{id}/images (new log entry) owner success, and deleted-test
  behaviour of both image uploads (owner success is covered for the
  placeholder upload; denial for unauthenticated, test share link and another
  user for both)
- POST /runner with an inline config (standalone test creation; only
  plan-based creation is covered)
- GET /runner/browser/{id} and POST /runner/browser/{id}/visit
  (front-channel browser endpoints)
- Expiry: expired share JWTs
- GET /jwks (intentionally public / low value)

Usage:
    python3 scripts/run-security-tests.py

Environment variables:
    CONFORMANCE_SERVER  Base URL of the server (default: https://localhost.emobix.co.uk:8443/)
    CONFORMANCE_SERVER_HTTP  Plain-http origin of the server, the one the mdoc document signer
                        certificate's CRL distribution point names (optional; when set, the
                        plain-http route to the CRL and the rejection of every other plain-http
                        path are checked)
    CONFORMANCE_TOKEN   API token of the user owning the test data (required; API tokens are never admin)
    CONFORMANCE_TOKEN_2 API token for a second, unrelated user (cross-user checks)
    CONFORMANCE_EXPIRED_TOKEN  API token whose stored expiry is already in the past (optional;
                        seeded directly in MongoDB, since the 24-hour TTL of a token
                        created over HTTP cannot be shortened)
    CONFORMANCE_TRACES_DIR  the server's browser.playwright.tracesDir as this script sees it
                        (optional; a trace is placed there for the trace list and download checks)
    CONFORMANCE_BUDGET_TOKEN  API token for a user whose RUN_BUDGET_OVERRIDE document allows one
                        test module an hour, on a server started with a run budget (optional)
"""

import base64
import io
import json
import os
import shutil
import sys
import time
import traceback
import urllib.parse
import zipfile

import httpx

# Add parent dir to path so we can import conformance.py
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

# Smallest valid PNG, for image-upload checks
TINY_PNG_DATA_URI = ("data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAA"
                     "DUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")

# Alphanumeric so it matches the private-link allowlist patterns and reaches the
# controller.
UNKNOWN_TEST_ID = "doesNotExist0"


def get_config():
    """Get server URL and token from environment."""
    base_url = os.environ.get("CONFORMANCE_SERVER", "https://localhost.emobix.co.uk:8443/")
    if not base_url.endswith("/"):
        base_url += "/"
    token = os.environ.get("CONFORMANCE_TOKEN")
    token_2 = os.environ.get("CONFORMANCE_TOKEN_2")
    expired_token = os.environ.get("CONFORMANCE_EXPIRED_TOKEN")
    verify_ssl = os.environ.get("CONFORMANCE_SSL_VERIFY", "false").lower() != "false"
    return base_url, token, token_2, expired_token, verify_ssl


def wait_for_server(base_url, token, verify_ssl, timeout=120):
    """Wait for the server to become ready."""
    print(f"  Waiting for server at {base_url} ...")
    headers = {}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            resp = httpx.get(f"{base_url}api/currentuser", verify=verify_ssl,
                             timeout=5, headers=headers)
            if resp.status_code < 500:
                print(f"  Server ready (HTTP {resp.status_code})")
                return
        except (httpx.ConnectError, httpx.ReadTimeout, httpx.ConnectTimeout):
            pass
        time.sleep(2)
    raise Exception(f"Server at {base_url} did not become ready within {timeout}s")


def create_test_plan(owner_client, base_url, plan_name, config_json, variant=None):
    """Create a test plan and return the plan ID and first module name."""
    api_url = f"{base_url}api/plan"
    params = {"planName": plan_name}
    if variant is not None:
        params["variant"] = json.dumps(variant)
    response = owner_client.post(api_url, params=params, content=config_json,
                                 headers={"Content-Type": "application/json"})
    if response.status_code != 201:
        raise Exception(f"Failed to create plan: HTTP {response.status_code} {response.text[:300]}")
    body = response.json()
    plan_id = body["id"]
    modules = body.get("modules", [])
    first_module_name = modules[0]["testModule"] if modules else None
    return plan_id, first_module_name


def create_test_from_plan(owner_client, base_url, plan_id, module_name):
    """Create a test instance from a plan module, return the test ID."""
    api_url = f"{base_url}api/runner"
    params = {"test": module_name, "plan": plan_id}
    response = owner_client.post(api_url, params=params)
    if response.status_code != 201:
        raise Exception(f"Failed to create test: HTTP {response.status_code} {response.text[:300]}")
    body = response.json()
    return body["id"]


def _extract_share_token(response):
    """Pull the JWT from a /share response and sanity-check it matches the `link`."""
    body = response.json()
    token = body["token"]
    link_token = urllib.parse.parse_qs(urllib.parse.urlparse(body["link"]).query)["token"][0]
    if token != link_token:
        raise Exception("Share response inconsistency: token field does not match link query parameter")
    return token


def generate_plan_share_link(owner_client, base_url, plan_id, exp_days="1"):
    """Generate a share link for a plan, return the JWT token."""
    api_url = f"{base_url}api/plan/{plan_id}/share"
    response = owner_client.post(api_url, params={"exp": exp_days})
    if response.status_code != 200:
        raise Exception(f"Failed to generate plan share link: HTTP {response.status_code} {response.text[:300]}")
    return _extract_share_token(response)


def generate_test_share_link(owner_client, base_url, test_id, exp_days="1"):
    """Generate a share link for a test, return the JWT token."""
    api_url = f"{base_url}api/info/{test_id}/share"
    response = owner_client.post(api_url, params={"exp": exp_days})
    if response.status_code != 200:
        raise Exception(f"Failed to generate test share link: HTTP {response.status_code} {response.text[:300]}")
    return _extract_share_token(response)


def bearer_client(base_url, jwt_token, verify_ssl):
    """Return an httpx.Client that sends the share JWT as Authorization: Bearer.

    Stateless: no cookies, no session. The server's API filter chain must recognise
    the JWT purely from the Authorization header via ShareJwtBearerAuthenticationProvider.
    """
    return httpx.Client(
        verify=verify_ssl,
        timeout=20,
        headers={"Authorization": f"Bearer {jwt_token}"})


def assert_valid_export_zip(runner, name, response, expected_test_ids):
    """Validate an export response: HTTP 200, application/zip Content-Type,
    body is a valid zip with intact CRCs, and contains a test-log-*.json for
    each expected test id."""
    runner.check_status(f"{name}: HTTP 200", response, 200)
    if response.status_code != 200:
        return
    content_type = response.headers.get("Content-Type", "")
    runner.check(f"{name}: Content-Type is application/zip",
                 content_type.startswith("application/zip"),
                 f"got Content-Type={content_type!r}")
    try:
        zf = zipfile.ZipFile(io.BytesIO(response.content))
    except zipfile.BadZipFile as e:
        runner.check(f"{name}: response body is a valid zip", False, str(e))
        return
    runner.check(f"{name}: response body is a valid zip", True)
    bad_entry = zf.testzip()
    runner.check(f"{name}: zip CRCs valid", bad_entry is None,
                 f"first bad entry: {bad_entry}")
    names = zf.namelist()
    for test_id in expected_test_ids:
        matches = [n for n in names if n.endswith(f"-{test_id}.json")]
        runner.check(f"{name}: zip contains test-log JSON for {test_id}",
                     len(matches) > 0, f"namelist sample: {names[:10]}")


def authenticate_private_link(base_url, jwt_token, verify_ssl):
    """
    Authenticate as a private link user via the OTT login flow.

    POST /login/ott with the token, follow the redirect to establish a session.
    Returns an httpx.Client with the authenticated session cookie.
    """
    client = httpx.Client(verify=verify_ssl, follow_redirects=False, timeout=20)

    ott_url = f"{base_url}login/ott"
    response = client.post(ott_url, data={"token": jwt_token})

    if response.status_code not in (302, 303):
        raise Exception(
            f"OTT login failed: expected redirect, got HTTP {response.status_code}. "
            f"Body: {response.text[:300]}")

    redirect_url = response.headers.get("Location", "")
    if redirect_url:
        if redirect_url.startswith("/"):
            redirect_url = base_url.rstrip("/") + redirect_url
        client.get(redirect_url)

    return client


class TestRunner:
    """Runs security tests and collects results."""

    def __init__(self):
        self.results = []
        self.failures = 0

    def check(self, name, condition, detail=""):
        if condition:
            self.results.append(("PASS", name, detail))
            print(f"  PASS: {name}")
        else:
            self.results.append(("FAIL", name, detail))
            self.failures += 1
            print(f"  FAIL: {name} -- {detail}")

    def check_status(self, name, response, expected_status):
        actual = response.status_code
        self.check(name, actual == expected_status,
                   f"expected HTTP {expected_status}, got {actual}")

    def check_status_in(self, name, response, expected_statuses):
        actual = response.status_code
        self.check(name, actual in expected_statuses,
                   f"expected HTTP status in {expected_statuses}, got {actual}")

    def summary(self):
        total = len(self.results)
        passed = total - self.failures
        print(f"\n{'=' * 60}")
        print(f"Security tests: {passed}/{total} passed, {self.failures} failed")
        if self.failures > 0:
            print("\nFailed tests:")
            for status, name, detail in self.results:
                if status == "FAIL":
                    print(f"  - {name}: {detail}")
        print(f"{'=' * 60}")
        return 1 if self.failures else 0


def _json_len(resp):
    """Length of a JSON array response, or -1 if the body is not a JSON array."""
    try:
        body = resp.json()
        return len(body) if isinstance(body, list) else -1
    except ValueError:
        return -1


def _row_ids(resp):
    """The _id values from a listing response (DataTables envelope or plain array)."""
    try:
        body = resp.json()
    except ValueError:
        return None
    rows = body.get("data") if isinstance(body, dict) else body
    if not isinstance(rows, list):
        return None
    return [row.get("_id") for row in rows if isinstance(row, dict)]


def wait_for_test_finished(client, base_url, test_id, label="test", timeout=30):
    """Wait until a test instance reaches a final state and stops writing log entries.

    Prints a NOTE and returns False if the deadline passes without a final state.
    """
    deadline = time.time() + timeout
    while time.time() < deadline:
        resp = client.get(f"{base_url}api/info/{test_id}")
        if resp.status_code == 200 and resp.json().get("status") in ("FINISHED", "INTERRUPTED"):
            return True
        time.sleep(1)
    print(f"  NOTE: {label} did not reach a final state within {timeout}s")
    return False


def dump_failing_conditions(client, base_url, test_id):
    """Print a test's FAILURE/WARNING log conditions, to diagnose a red CI run."""
    resp = client.get(f"{base_url}api/log/{test_id}")
    for entry in (resp.json() if resp.status_code == 200 else []):
        if entry.get("result") in ("FAILURE", "WARNING"):
            print(f"    {entry.get('result')}: {entry.get('src')}: {entry.get('msg')}")


def is_der_crl(resp):
    """A 200 carrying a DER encoded CRL under its RFC 2585 media type."""
    return (resp.status_code == 200
            and resp.headers.get("content-type", "").startswith("application/pkix-crl")
            and len(resp.content) > 0 and resp.content[0] == 0x30)


def unauthenticated_get(base_url, path, verify_ssl, params=None):
    """One-shot GET with no Authorization header, for 'requires auth -> 401' probes."""
    with httpx.Client(verify=verify_ssl, timeout=10) as client:
        return client.get(f"{base_url}{path}", params=params)


def run_tests():
    base_url, token, token_2, expired_token, verify_ssl = get_config()
    print(f"Server: {base_url}")
    print(f"SSL verify: {verify_ssl}")

    if not token:
        print("ERROR: CONFORMANCE_TOKEN not set. Required for security tests.")
        print("Run via: ./scripts/run-integration-tests.sh --security-tests")
        return 1

    def second_user_client():
        """A bearer client for the second, unrelated user (CONFORMANCE_TOKEN_2)."""
        return bearer_client(base_url, token_2, verify_ssl)

    runner = TestRunner()

    def check_traces_status(name, client, trace_test_id, expected_status, query=""):
        """Checks both Playwright trace endpoints of a test: the list and the download of a visit."""
        for what, path in (("list", "traces"), ("download", "traces/1")):
            resp = client.get(f"{base_url}api/log/{trace_test_id}/{path}{query}")
            runner.check_status(f"{name} ({what})", resp, expected_status)

    wait_for_server(base_url, token, verify_ssl)

    # --- Precondition: verify server is NOT in dev mode ---
    # In dev mode, DummyUserFilter auto-authenticates all requests, which would
    # make unauthenticated rejection tests pass incorrectly (200 instead of 401).
    print("\n--- Precondition: verifying server is not in dev mode ---")
    probe = httpx.Client(verify=verify_ssl, timeout=10)
    probe_resp = probe.get(f"{base_url}api/currentuser")
    probe.close()
    if probe_resp.status_code == 200:
        print("  FATAL: Unauthenticated request returned 200.")
        print("  The server appears to be running in dev mode (DummyUserFilter active).")
        print("  Security tests require --fintechlabs.devmode=false.")
        return 1
    print(f"  OK: unauthenticated request returned HTTP {probe_resp.status_code}")

    # --- Setup phase: create test data as the owning user (API tokens only ever get ROLE_USER) ---
    print("\n--- Setup: Creating test data as the owning user ---")

    owner_client = httpx.Client(verify=verify_ssl, timeout=20)
    owner_client.headers = {
        "Content-Type": "application/json",
        "Authorization": f"Bearer {token}",
    }

    # Verify the API token works
    resp = owner_client.get(f"{base_url}api/currentuser")
    if resp.status_code != 200:
        print(f"ERROR: API token rejected (HTTP {resp.status_code}). Check CONFORMANCE_TOKEN.")
        owner_client.close()
        return 1
    user_info = resp.json()
    print(f"  Token user: {user_info.get('displayName', 'unknown')}")

    # Minimal config for the OIDC config test plan
    config = json.dumps({
        "description": "security-test",
        "server": {
            "discoveryUrl": "https://example.com/.well-known/openid-configuration"
        }
    })
    plan_name = "oidcc-config-certification-test-plan"

    plan_id, first_module = create_test_plan(owner_client, base_url, plan_name, config)
    print(f"  Created plan: {plan_id} (module: {first_module})")

    # A second test in the same plan: test-level shares grant access to every
    # test in the containing plan, not just the shared one. Created first so
    # test_id stays the module's latest instance, which plan publish and
    # plan export operate on.
    sibling_test_id = create_test_from_plan(owner_client, base_url, plan_id, first_module)
    print(f"  Created sibling test: {sibling_test_id}")

    test_id = create_test_from_plan(owner_client, base_url, plan_id, first_module)
    print(f"  Created test: {test_id}")

    # Publish the plan (needed for public access tests)
    publish_resp = owner_client.post(
        f"{base_url}api/plan/{plan_id}/publish",
        content=json.dumps({"publish": "everything"}),
        headers={"Content-Type": "application/json"})
    if publish_resp.status_code != 200:
        raise Exception(f"Failed to publish plan: HTTP {publish_resp.status_code} {publish_resp.text[:300]}")
    print(f"  Published plan: {plan_id}")

    # Create a second (unpublished) plan for "cannot access other plans" tests
    other_plan_id, other_module = create_test_plan(owner_client, base_url, plan_name, config)
    other_test_id = create_test_from_plan(owner_client, base_url, other_plan_id, other_module)
    print(f"  Created other plan: {other_plan_id} (test: {other_test_id})")

    # Generate plan-level share link
    plan_jwt = generate_plan_share_link(owner_client, base_url, plan_id)
    print(f"  Generated plan share link (length: {len(plan_jwt)})")

    # Generate test-level share link
    test_jwt = generate_test_share_link(owner_client, base_url, test_id)
    print(f"  Generated test share link (length: {len(test_jwt)})")

    print("\n--- Pagination: owner access and invalid offsets ---")
    for endpoint in ("api/plan", "api/log"):
        resp = owner_client.get(f"{base_url}{endpoint}", params={"start": 10, "length": 10})
        runner.check_status(f"Pagination: owner can page {endpoint}", resp, 200)
        for params in ({"start": -1, "length": 10}, {"start": 15, "length": 10},
                       {"start": 5, "length": 0}, {"start": 5}):
            resp = owner_client.get(f"{base_url}{endpoint}", params=params)
            runner.check_status(f"Pagination: {endpoint} rejects {params}", resp, 400)
            runner.check(f"Pagination: {endpoint} returns a JSON error for {params}",
                         resp.headers.get("content-type", "").startswith("application/json")
                         and bool(resp.json().get("error")),
                         f"HTTP {resp.status_code}, body={resp.text[:200]}")

    # ===================================================================
    # 1. PLAN SHARING TESTS
    # ===================================================================
    print("\n--- 1. Plan sharing: authenticating as private link user ---")
    pl_client = authenticate_private_link(base_url, plan_jwt, verify_ssl)
    print("  Authenticated successfully")

    # Precondition check
    print("\n--- 1. Plan sharing: precondition check ---")
    resp = pl_client.get(f"{base_url}api/currentuser")
    if resp.status_code == 200:
        user_info = resp.json()
        is_guest = user_info.get("isGuest", False)
        is_admin = user_info.get("isAdmin", True)
        runner.check("Plan share: user is guest", is_guest,
                     f"isGuest={is_guest}")
        runner.check("Plan share: user is not admin", not is_admin,
                     f"isAdmin={is_admin}")
        if not is_guest or is_admin:
            print("\n  FATAL: Private link user has wrong identity. Skipping.")
            pl_client.close()
            owner_client.close()
            return runner.summary()
    else:
        runner.check("Plan share: can access currentuser", False,
                     f"HTTP {resp.status_code}")
        print("  FATAL: Cannot verify identity. Skipping.")
        pl_client.close()
        owner_client.close()
        return runner.summary()

    # Allowed access
    print("\n--- 1. Plan sharing: allowed access ---")
    resp = pl_client.get(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Plan share: can view shared plan", resp, 200)

    resp = pl_client.get(f"{base_url}api/info/{test_id}")
    runner.check_status("Plan share: can view test info", resp, 200)

    resp = pl_client.get(f"{base_url}api/log/{test_id}")
    runner.check_status("Plan share: can view test log", resp, 200)

    resp = pl_client.get(f"{base_url}api/plan/{plan_id}/findings")
    runner.check("Plan share: can view shared plan findings",
                 resp.status_code == 200 and isinstance(resp.json().get("findings"), list),
                 f"HTTP {resp.status_code}")

    resp = pl_client.get(f"{base_url}plan-detail.html?plan={plan_id}")
    runner.check_status("Plan share: can view plan-detail page", resp, 200)

    resp = pl_client.get(f"{base_url}log-detail.html?log={test_id}")
    runner.check_status("Plan share: can view log-detail page", resp, 200)

    # Per-test export is in the private-link allowlist (the "Download Logs"
    # buttons on plan-detail and log-detail); plan-wide export is not, so it
    # gets 403 from the security layer even for the shared plan.
    resp = pl_client.get(f"{base_url}api/log/exporthtml/{test_id}")
    assert_valid_export_zip(runner, "Plan share: can export shared test html", resp, [test_id])

    resp = pl_client.get(f"{base_url}api/log/export/{test_id}")
    assert_valid_export_zip(runner, "Plan share: can export shared test zip", resp, [test_id])

    resp = pl_client.get(f"{base_url}api/plan/exporthtml/{plan_id}")
    runner.check_status("Plan share: cannot export shared plan (not in allowlist)", resp, 403)

    # Likewise the Playwright trace (screenshots and DOM snapshots of every page the scripted
    # browser visited, login form included) is a three-segment URI outside the allowlist
    check_traces_status("Plan share: cannot reach shared test traces (not in allowlist)", pl_client, test_id, 403)

    # Denied access
    print("\n--- 1. Plan sharing: denied access ---")
    resp = pl_client.get(f"{base_url}api/plan/{other_plan_id}")
    runner.check_status("Plan share: cannot view other plan", resp, 404)

    resp = pl_client.get(f"{base_url}api/plan/{other_plan_id}/findings")
    runner.check_status("Plan share: cannot view other plan findings", resp, 404)

    # /api/log/{id} is in the private-link allowlist, so the security layer doesn't
    # reject the request; the controller must enforce that the test is in the
    # shared plan. A previous bug filtered by "currentUser" in the deny branch,
    # which for private-link users equals the shared-asset owner and so leaked
    # logs of any other test owned by that owner.
    resp = pl_client.get(f"{base_url}api/log/{other_test_id}")
    runner.check("Plan share: log of test in other plan returns no entries",
                 resp.status_code == 200 and resp.json() == [],
                 f"HTTP {resp.status_code} body={resp.text[:200]}")

    resp = pl_client.get(f"{base_url}api/plan/exporthtml/{other_plan_id}")
    runner.check_status("Plan share: cannot export other plan", resp, 403)

    # Per-test export passes the security layer, so the controller must scope it
    # to the shared plan. A test outside it returns the same 404 as an unknown
    # id, so existence does not leak.
    resp = pl_client.get(f"{base_url}api/log/exporthtml/{other_test_id}")
    runner.check_status("Plan share: cannot export other test html", resp, 404)

    resp = pl_client.get(f"{base_url}api/log/export/{other_test_id}")
    runner.check_status("Plan share: cannot export other test zip", resp, 404)

    resp = pl_client.get(f"{base_url}api/log/export/{UNKNOWN_TEST_ID}")
    runner.check_status("Plan share: export of unknown test zip", resp, 404)

    resp = pl_client.get(f"{base_url}api/log/exporthtml/{UNKNOWN_TEST_ID}")
    runner.check_status("Plan share: export of unknown test html", resp, 404)

    check_traces_status("Plan share: cannot reach other test traces", pl_client, other_test_id, 403)

    resp = pl_client.post(f"{base_url}api/info/{test_id}/publish",
                          content=json.dumps({"publish": "summary"}),
                          headers={"Content-Type": "application/json"})
    runner.check_status("Plan share: cannot publish test", resp, 403)

    resp = pl_client.post(f"{base_url}api/plan/{plan_id}/share", params={"exp": "1"})
    runner.check_status("Plan share: cannot create share link", resp, 403)

    resp = pl_client.post(f"{base_url}api/info/{test_id}/share", params={"exp": "1"})
    runner.check_status("Plan share: cannot share test", resp, 403)

    resp = pl_client.post(f"{base_url}api/plan/{plan_id}/publish")
    runner.check_status("Plan share: cannot publish", resp, 403)

    resp = pl_client.post(f"{base_url}api/plan/{plan_id}/makemutable")
    runner.check_status("Plan share: cannot make mutable", resp, 403)

    resp = pl_client.delete(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Plan share: cannot delete", resp, 403)

    resp = pl_client.post(f"{base_url}api/plan",
                          params={"planName": plan_name},
                          content=config,
                          headers={"Content-Type": "application/json"})
    runner.check_status("Plan share: cannot create new plan", resp, 403)

    resp = pl_client.get(f"{base_url}plan-detail.html?plan={other_plan_id}")
    runner.check_status_in("Plan share: cannot view other plan page", resp, {403, 302})

    # Token API denied for private link users
    resp = pl_client.get(f"{base_url}api/token")
    runner.check_status("Plan share: cannot list tokens", resp, 403)

    # Favorite-plans API denied for private link users (not in the small
    # allowlist above; the same denyAll branch that blocks /api/token).
    resp = pl_client.get(f"{base_url}api/favorite-plans")
    runner.check_status("Plan share: cannot list favorite plans", resp, 403)

    # ?public=true endpoints (the public matcher) must stay reachable for
    # private-link users: the shared log-detail page fetches
    # /api/ui/spec_links?public=true and /api/ui/spec_section_links?public=true to
    # render spec-reference links, and the endpoints are world-readable anonymously
    # anyway. Guards the rule ordering in WebSecurityResourceServerConfig (public
    # permit BEFORE the private-link deny).
    for endpoint in ("spec_links", "spec_section_links"):
        resp = pl_client.get(f"{base_url}api/ui/{endpoint}", params={"public": "true"})
        body = resp.json() if resp.status_code == 200 else None
        runner.check(f"Plan share: {endpoint}?public reachable (log-detail needs it)",
                     isinstance(body, dict) and len(body) > 0,
                     f"HTTP {resp.status_code}")

        resp = pl_client.get(f"{base_url}api/ui/{endpoint}")
        runner.check_status(f"Plan share: {endpoint} without ?public still denied", resp, 403)

    # ...but ?public=true must not open endpoints outside the public matcher
    resp = pl_client.get(f"{base_url}api/token", params={"public": "true"})
    runner.check_status("Plan share: ?public does not open the token API", resp, 403)

    # Invalid tokens
    print("\n--- 1. Plan sharing: invalid tokens ---")
    tampered = list(plan_jwt)
    last_dot = plan_jwt.rfind(".")
    tampered[last_dot + 1] = "B" if tampered[last_dot + 1] == "A" else "A"

    bad_client = httpx.Client(verify=verify_ssl, follow_redirects=False, timeout=20)
    resp = bad_client.post(f"{base_url}login/ott", data={"token": "".join(tampered)})
    runner.check("Tampered token rejected",
                 resp.status_code != 302 or "error" in resp.headers.get("Location", ""),
                 f"HTTP {resp.status_code}, Location: {resp.headers.get('Location', 'none')}")
    bad_client.close()

    garbage_client = httpx.Client(verify=verify_ssl, follow_redirects=False, timeout=20)
    resp = garbage_client.post(f"{base_url}login/ott", data={"token": "not-a-jwt"})
    runner.check("Garbage token rejected",
                 resp.status_code != 302 or "error" in resp.headers.get("Location", ""),
                 f"HTTP {resp.status_code}, Location: {resp.headers.get('Location', 'none')}")
    garbage_client.close()

    pl_client.close()

    # ===================================================================
    # 2. TEST-LEVEL SHARING TESTS
    # ===================================================================
    print("\n--- 2. Test sharing: authenticating ---")
    tl_client = authenticate_private_link(base_url, test_jwt, verify_ssl)
    print("  Authenticated successfully")

    resp = tl_client.get(f"{base_url}api/currentuser")
    if resp.status_code == 200:
        tl_info = resp.json()
        runner.check("Test share: user is guest", tl_info.get("isGuest", False),
                     f"isGuest={tl_info.get('isGuest')}")

    print("\n--- 2. Test sharing: access control ---")
    resp = tl_client.get(f"{base_url}api/info/{test_id}")
    runner.check_status("Test share: can view shared test info", resp, 200)

    resp = tl_client.get(f"{base_url}api/log/{test_id}")
    runner.check_status("Test share: can view shared test log", resp, 200)

    resp = tl_client.get(f"{base_url}log-detail.html?log={test_id}")
    runner.check_status("Test share: can view log-detail page", resp, 200)

    resp = tl_client.get(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Test share: can view plan containing test", resp, 200)

    resp = tl_client.get(f"{base_url}api/plan/{other_plan_id}")
    runner.check_status("Test share: cannot view other plan", resp, 404)

    # A test-level share reaches the containing plan, and so its findings too.
    resp = tl_client.get(f"{base_url}api/plan/{plan_id}/findings")
    runner.check_status("Test share: can view findings of plan containing test", resp, 200)

    resp = tl_client.get(f"{base_url}api/plan/{other_plan_id}/findings")
    runner.check_status("Test share: cannot view other plan findings", resp, 404)

    resp = tl_client.post(f"{base_url}api/log/{test_id}/images/placeholder1",
                          content=TINY_PNG_DATA_URI, headers={"Content-Type": "text/plain"})
    runner.check_status_in("Test share: cannot upload an image to a placeholder", resp, [401, 403])

    resp = tl_client.get(f"{base_url}api/info/{other_test_id}")
    runner.check_status("Test share: cannot view other test", resp, 404)

    resp = tl_client.get(f"{base_url}api/log/{other_test_id}")
    runner.check("Test share: log of test in other plan returns no entries",
                 resp.status_code == 200 and resp.json() == [],
                 f"HTTP {resp.status_code} body={resp.text[:200]}")

    # Same allowlist applies to test-level shares: per-test export is allowed
    # for the shared plan's tests, plan-wide export is not.
    resp = tl_client.get(f"{base_url}api/log/exporthtml/{test_id}")
    assert_valid_export_zip(runner, "Test share: can export shared test html", resp, [test_id])

    resp = tl_client.get(f"{base_url}api/log/export/{test_id}")
    assert_valid_export_zip(runner, "Test share: can export shared test zip", resp, [test_id])

    resp = tl_client.get(f"{base_url}api/log/export/{sibling_test_id}")
    assert_valid_export_zip(runner, "Test share: can export other test in shared plan",
                            resp, [sibling_test_id])

    resp = tl_client.get(f"{base_url}api/plan/exporthtml/{plan_id}")
    runner.check_status("Test share: cannot export plan (not in allowlist)", resp, 403)

    resp = tl_client.get(f"{base_url}api/log/exporthtml/{other_test_id}")
    runner.check_status("Test share: cannot export other test html", resp, 404)

    resp = tl_client.get(f"{base_url}api/log/export/{other_test_id}")
    runner.check_status("Test share: cannot export other test zip", resp, 404)

    check_traces_status("Test share: cannot reach shared test traces (not in allowlist)", tl_client, test_id, 403)

    check_traces_status("Test share: cannot reach other test traces", tl_client, other_test_id, 403)

    resp = tl_client.post(f"{base_url}api/info/{test_id}/publish",
                          content=json.dumps({"publish": "summary"}),
                          headers={"Content-Type": "application/json"})
    runner.check_status("Test share: cannot publish test", resp, 403)

    tl_client.close()

    # ===================================================================
    # 2b. SHARE-LINK JWT AS API BEARER TOKEN (plan-level)
    # ===================================================================
    # Same allow/deny matrix as the session flow above, but the JWT is sent
    # directly as Authorization: Bearer on the /api/* filter chain — no
    # /login/ott dance, no session cookie.
    print("\n--- 2b. Plan JWT as Bearer: precondition check ---")
    plan_bearer = bearer_client(base_url, plan_jwt, verify_ssl)

    resp = plan_bearer.get(f"{base_url}api/currentuser")
    runner.check_status("Plan JWT Bearer: currentuser reachable", resp, 200)
    if resp.status_code == 200:
        info = resp.json()
        runner.check("Plan JWT Bearer: user is guest",
                     info.get("isGuest", False),
                     f"isGuest={info.get('isGuest')}")
        runner.check("Plan JWT Bearer: user is not admin",
                     not info.get("isAdmin", True),
                     f"isAdmin={info.get('isAdmin')}")

    print("\n--- 2b. Plan JWT as Bearer: allowed access ---")
    resp = plan_bearer.get(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Plan JWT Bearer: can view shared plan", resp, 200)

    resp = plan_bearer.get(f"{base_url}api/info/{test_id}")
    runner.check_status("Plan JWT Bearer: can view test info", resp, 200)

    resp = plan_bearer.get(f"{base_url}api/log/{test_id}")
    runner.check_status("Plan JWT Bearer: can view test log", resp, 200)

    resp = plan_bearer.get(f"{base_url}api/log/export/{test_id}")
    assert_valid_export_zip(runner, "Plan JWT Bearer: can export shared test zip", resp, [test_id])

    resp = plan_bearer.get(f"{base_url}api/log/exporthtml/{test_id}")
    assert_valid_export_zip(runner, "Plan JWT Bearer: can export shared test html", resp, [test_id])

    print("\n--- 2b. Plan JWT as Bearer: denied access ---")
    resp = plan_bearer.get(f"{base_url}api/plan/{other_plan_id}")
    runner.check_status("Plan JWT Bearer: cannot view other plan", resp, 404)

    resp = plan_bearer.get(f"{base_url}api/plan/{plan_id}/findings")
    runner.check_status("Plan JWT Bearer: can view shared plan findings", resp, 200)

    resp = plan_bearer.get(f"{base_url}api/plan/{other_plan_id}/findings")
    runner.check_status("Plan JWT Bearer: cannot view other plan findings", resp, 404)

    resp = plan_bearer.get(f"{base_url}api/log/{other_test_id}")
    runner.check("Plan JWT Bearer: log of test in other plan returns no entries",
                 resp.status_code == 200 and resp.json() == [],
                 f"HTTP {resp.status_code} body={resp.text[:200]}")

    resp = plan_bearer.get(f"{base_url}api/log/export/{other_test_id}")
    runner.check_status("Plan JWT Bearer: cannot export other test zip", resp, 404)

    resp = plan_bearer.get(f"{base_url}api/log/exporthtml/{other_test_id}")
    runner.check_status("Plan JWT Bearer: cannot export other test html", resp, 404)

    resp = plan_bearer.get(f"{base_url}api/log/export/{UNKNOWN_TEST_ID}")
    runner.check_status("Plan JWT Bearer: export of unknown test zip", resp, 404)

    resp = plan_bearer.get(f"{base_url}api/log/exporthtml/{UNKNOWN_TEST_ID}")
    runner.check_status("Plan JWT Bearer: export of unknown test html", resp, 404)

    resp = plan_bearer.get(f"{base_url}api/plan/exporthtml/{plan_id}")
    runner.check_status("Plan JWT Bearer: cannot export shared plan (not in allowlist)", resp, 403)

    check_traces_status("Plan JWT Bearer: cannot reach shared test traces", plan_bearer, test_id, 403)

    resp = plan_bearer.post(f"{base_url}api/plan/{plan_id}/share", params={"exp": "1"})
    runner.check_status("Plan JWT Bearer: cannot create share link", resp, 403)

    resp = plan_bearer.post(f"{base_url}api/info/{test_id}/share", params={"exp": "1"})
    runner.check_status("Plan JWT Bearer: cannot share test", resp, 403)

    resp = plan_bearer.post(f"{base_url}api/plan/{plan_id}/publish")
    runner.check_status("Plan JWT Bearer: cannot publish", resp, 403)

    resp = plan_bearer.delete(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Plan JWT Bearer: cannot delete plan", resp, 403)

    resp = plan_bearer.post(f"{base_url}api/plan",
                            params={"planName": plan_name},
                            content=config,
                            headers={"Content-Type": "application/json"})
    runner.check_status("Plan JWT Bearer: cannot create new plan", resp, 403)

    resp = plan_bearer.get(f"{base_url}api/token")
    runner.check_status("Plan JWT Bearer: cannot list tokens", resp, 403)

    resp = plan_bearer.get(f"{base_url}api/favorite-plans")
    runner.check_status("Plan JWT Bearer: cannot list favorite plans", resp, 403)

    # Collection endpoints are not in the private-link allow-list
    resp = plan_bearer.get(f"{base_url}api/log")
    runner.check_status_in("Plan JWT Bearer: cannot list all logs", resp, {401, 403})

    for endpoint in ("api/plan", "api/log"):
        resp = plan_bearer.get(f"{base_url}{endpoint}", params={"start": 15, "length": 10})
        runner.check_status_in(f"Plan JWT Bearer: invalid pagination cannot reach {endpoint}",
                               resp, {401, 403})

    # Other /api/* endpoints not in the private-link allow-list
    resp = plan_bearer.get(f"{base_url}api/runner/available")
    runner.check_status_in("Plan JWT Bearer: cannot hit runner", resp, {401, 403})

    resp = plan_bearer.get(f"{base_url}api/runner/budget")
    runner.check_status_in("Plan JWT Bearer: cannot hit the run budget", resp, {401, 403})

    resp = plan_bearer.get(f"{base_url}api/server")
    runner.check_status_in("Plan JWT Bearer: cannot hit api/server", resp, {401, 403})

    # HTML pages are served by the non-API filter chain which has no BearerTokenAuthenticationFilter.
    # The Bearer JWT therefore cannot reach log-detail.html / plan-detail.html — those require a
    # /login/ott-established session. Expect redirect to login or 401/403.
    plan_bearer_no_redirect = httpx.Client(
        verify=verify_ssl, timeout=20, follow_redirects=False,
        headers={"Authorization": f"Bearer {plan_jwt}"})
    resp = plan_bearer_no_redirect.get(f"{base_url}plan-detail.html?plan={plan_id}")
    runner.check_status_in("Plan JWT Bearer: cannot access plan-detail.html",
                           resp, {302, 401, 403})
    resp = plan_bearer_no_redirect.get(f"{base_url}log-detail.html?log={test_id}")
    runner.check_status_in("Plan JWT Bearer: cannot access log-detail.html",
                           resp, {302, 401, 403})
    plan_bearer_no_redirect.close()

    plan_bearer.close()

    # ===================================================================
    # 2c. SHARE-LINK JWT AS API BEARER TOKEN (test-level)
    # ===================================================================
    print("\n--- 2c. Test JWT as Bearer: access control ---")
    test_bearer = bearer_client(base_url, test_jwt, verify_ssl)

    resp = test_bearer.get(f"{base_url}api/currentuser")
    runner.check_status("Test JWT Bearer: currentuser reachable", resp, 200)
    if resp.status_code == 200:
        runner.check("Test JWT Bearer: user is guest",
                     resp.json().get("isGuest", False),
                     f"isGuest={resp.json().get('isGuest')}")

    resp = test_bearer.get(f"{base_url}api/info/{test_id}")
    runner.check_status("Test JWT Bearer: can view shared test info", resp, 200)

    resp = test_bearer.get(f"{base_url}api/log/{test_id}")
    runner.check_status("Test JWT Bearer: can view shared test log", resp, 200)

    resp = test_bearer.get(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Test JWT Bearer: can view containing plan", resp, 200)

    resp = test_bearer.get(f"{base_url}api/info/{other_test_id}")
    runner.check_status("Test JWT Bearer: cannot view other test", resp, 404)

    resp = test_bearer.get(f"{base_url}api/plan/{other_plan_id}")
    runner.check_status("Test JWT Bearer: cannot view other plan", resp, 404)

    resp = test_bearer.get(f"{base_url}api/log/{other_test_id}")
    runner.check("Test JWT Bearer: log of test in other plan returns no entries",
                 resp.status_code == 200 and resp.json() == [],
                 f"HTTP {resp.status_code} body={resp.text[:200]}")

    resp = test_bearer.get(f"{base_url}api/log/export/{test_id}")
    assert_valid_export_zip(runner, "Test JWT Bearer: can export shared test zip", resp, [test_id])

    resp = test_bearer.get(f"{base_url}api/log/exporthtml/{test_id}")
    assert_valid_export_zip(runner, "Test JWT Bearer: can export shared test html", resp, [test_id])

    resp = test_bearer.get(f"{base_url}api/log/export/{other_test_id}")
    runner.check_status("Test JWT Bearer: cannot export other test zip", resp, 404)

    resp = test_bearer.get(f"{base_url}api/log/exporthtml/{other_test_id}")
    runner.check_status("Test JWT Bearer: cannot export other test html", resp, 404)

    resp = test_bearer.get(f"{base_url}api/log/export/{UNKNOWN_TEST_ID}")
    runner.check_status("Test JWT Bearer: export of unknown test zip", resp, 404)

    check_traces_status("Test JWT Bearer: cannot reach shared test traces", test_bearer, test_id, 403)

    test_bearer.close()

    # ===================================================================
    # 2d. INVALID BEARER JWTs
    # ===================================================================
    print("\n--- 2d. Invalid Bearer JWTs ---")

    tampered_jwt = list(plan_jwt)
    last_dot = plan_jwt.rfind(".")
    tampered_jwt[last_dot + 1] = "B" if tampered_jwt[last_dot + 1] == "A" else "A"
    tamper_client = bearer_client(base_url, "".join(tampered_jwt), verify_ssl)
    resp = tamper_client.get(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Bearer JWT: tampered signature rejected", resp, 401)
    tamper_client.close()

    garbage_client = bearer_client(base_url, "not-a-jwt", verify_ssl)
    resp = garbage_client.get(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Bearer JWT: malformed token rejected", resp, 401)
    garbage_client.close()

    # Regression: the admin API token used throughout these tests is presented
    # as Authorization: Bearer and continues to work — this validates the
    # two-provider chain order in WebSecurityResourceServerConfig.
    api_token_bearer = bearer_client(base_url, token, verify_ssl)
    resp = api_token_bearer.get(f"{base_url}api/currentuser")
    runner.check_status("Bearer regression: opaque API token still authenticates", resp, 200)
    # The API-token principal is a JwtAuthenticationToken carrying only the
    # owner's iss and sub; the display name must still resolve (to the subject)
    # rather than come back empty.
    if resp.status_code == 200:
        display_name = resp.json().get("displayName")
        runner.check("Bearer regression: opaque API token resolves to a display name",
                     bool(display_name), f"displayName={display_name!r}")
    api_token_bearer.close()

    # An API token past its stored expiry is rejected as unauthenticated, not
    # turned into a server error while building the principal.
    if expired_token:
        expired_bearer = bearer_client(base_url, expired_token, verify_ssl)
        resp = expired_bearer.get(f"{base_url}api/currentuser")
        runner.check_status("Bearer: expired API token rejected", resp, 401)
        resp = expired_bearer.get(f"{base_url}api/plan/{plan_id}")
        runner.check_status("Bearer: expired API token cannot read the owner's plan", resp, 401)
        expired_bearer.close()
    else:
        print("  NOTE: CONFORMANCE_EXPIRED_TOKEN not set; skipping expired API token checks")

    # ===================================================================
    # 2e. RUNNER WAIT-STATE LONG-POLL ENDPOINT (/api/runner/{id}/wait-state)
    # ===================================================================
    # The long-poll endpoint mirrors getTestStatus auth: getRunningTestById
    # applies owner/admin filtering and returns null (-> 404) for both unknown
    # and not-authorized tests, so existence is never leaked. It lives under
    # /api/runner/** which is NOT in the private-link allow-list, so share-link
    # users must be rejected by the security layer. timeoutMs=1 keeps every call
    # fast: the server clamps to >=1ms and returns {"timeout":true} promptly
    # instead of holding the connection for the default 30s.
    print("\n--- 2e. Runner wait-state endpoint ---")

    # Owner/admin can wait on their own test (200 regardless of current state).
    resp = owner_client.get(f"{base_url}api/runner/{test_id}/wait-state",
                            params={"states": "FINISHED", "timeoutMs": 1})
    runner.check_status("Wait-state: owner/admin can wait on own test", resp, 200)

    # Unknown test id -> 404 carrying a JSON {"error":"test not found"} body (not
    # Spring's generic HTML 404), so the error is machine-readable and consistent
    # with the success responses. Same 404 for unknown and not-authorized: no leak.
    resp = owner_client.get(f"{base_url}api/runner/does-not-exist-xyz/wait-state",
                            params={"states": "FINISHED", "timeoutMs": 1})
    runner.check_status("Wait-state: unknown test returns 404", resp, 404)
    runner.check("Wait-state: 404 carries JSON 'test not found' marker",
                 resp.headers.get("content-type", "").startswith("application/json")
                 and resp.json().get("error") == "test not found",
                 f"content-type={resp.headers.get('content-type')!r} body={resp.text[:200]}")

    # Share-link (private-link) users must NOT reach runner endpoints at all:
    # /api/runner/** is outside the private-link allow-list, so both a plan-level
    # and a test-level share token are rejected (401/403) — even the test-level
    # token that legitimately grants info/log access to this very test cannot use
    # it to drive the runner.
    ws_test_bearer = bearer_client(base_url, test_jwt, verify_ssl)
    resp = ws_test_bearer.get(f"{base_url}api/runner/{test_id}/wait-state",
                              params={"states": "FINISHED", "timeoutMs": 1})
    runner.check_status_in("Wait-state: test-share token cannot reach runner", resp, {401, 403})
    ws_test_bearer.close()

    ws_plan_bearer = bearer_client(base_url, plan_jwt, verify_ssl)
    resp = ws_plan_bearer.get(f"{base_url}api/runner/{test_id}/wait-state",
                              params={"states": "FINISHED", "timeoutMs": 1})
    runner.check_status_in("Wait-state: plan-share token cannot reach runner", resp, {401, 403})
    ws_plan_bearer.close()

    # ===================================================================
    # 3. UNAUTHENTICATED ACCESS REJECTION
    # ===================================================================
    print("\n--- 3. Unauthenticated access rejection ---")
    noauth_client = httpx.Client(verify=verify_ssl, timeout=20)

    resp = noauth_client.get(f"{base_url}api/plan")
    runner.check_status("Unauth: plan list rejected", resp, 401)

    for endpoint in ("api/plan", "api/log"):
        resp = noauth_client.get(f"{base_url}{endpoint}", params={"start": 15, "length": 10})
        runner.check_status(f"Unauth: invalid pagination cannot reach {endpoint}", resp, 401)

    resp = noauth_client.get(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Unauth: plan detail rejected", resp, 401)

    resp = noauth_client.get(f"{base_url}api/plan/{plan_id}/findings")
    runner.check_status("Unauth: plan findings rejected", resp, 401)

    # two path segments, so outside the public matcher even for a published plan
    resp = noauth_client.get(f"{base_url}api/plan/{plan_id}/findings", params={"public": "true"})
    runner.check_status("Unauth: plan findings rejected even with ?public", resp, 401)

    resp = noauth_client.get(f"{base_url}api/info/{test_id}")
    runner.check_status("Unauth: test info rejected", resp, 401)

    resp = noauth_client.get(f"{base_url}api/log/{test_id}")
    runner.check_status("Unauth: test log rejected", resp, 401)

    check_traces_status("Unauth: test traces rejected", noauth_client, test_id, 401)

    resp = noauth_client.get(f"{base_url}api/runner/available")
    runner.check_status("Unauth: runner rejected", resp, 401)

    resp = noauth_client.get(f"{base_url}api/runner/budget")
    runner.check_status("Unauth: run budget rejected", resp, 401)

    resp = owner_client.get(f"{base_url}api/runner/budget")
    runner.check("Owner: run budget answers with a list of windows",
                 resp.status_code == 200 and isinstance(resp.json().get("windows"), list),
                 f"HTTP {resp.status_code} {resp.text[:300]}")

    resp = noauth_client.get(f"{base_url}api/runner/{test_id}/wait-state",
                             params={"states": "FINISHED", "timeoutMs": 1})
    runner.check_status("Unauth: wait-state rejected", resp, 401)

    resp = noauth_client.post(f"{base_url}api/plan",
                              params={"planName": plan_name},
                              content=config,
                              headers={"Content-Type": "application/json"})
    runner.check_status("Unauth: create plan rejected", resp, 401)

    resp = noauth_client.get(f"{base_url}api/currentuser")
    runner.check_status("Unauth: currentuser rejected", resp, 401)

    resp = noauth_client.post(f"{base_url}api/log/{test_id}/images/placeholder1",
                              content=TINY_PNG_DATA_URI, headers={"Content-Type": "text/plain"})
    runner.check_status("Unauth: image upload to placeholder rejected", resp, 401)

    resp = noauth_client.get(f"{base_url}api/token")
    runner.check_status("Unauth: token list rejected", resp, 401)

    resp = noauth_client.request("DELETE", f"{base_url}api/plan",
                                 params={"owner": "nobody", "confirm": "0"})
    runner.check_status("Unauth: bulk plan delete rejected", resp, 401)

    resp = noauth_client.get(f"{base_url}api/plan/delete-preview", params={"owner": "nobody"})
    runner.check_status("Unauth: bulk delete preview rejected", resp, 401)

    resp = noauth_client.get(f"{base_url}api/plan/delete-status")
    runner.check_status("Unauth: bulk delete status rejected", resp, 401)

    resp = noauth_client.post(f"{base_url}api/plan/delete-cancel")
    runner.check_status("Unauth: bulk delete cancel rejected", resp, 401)

    resp = noauth_client.get(f"{base_url}api/statistics/overview")
    runner.check_status("Unauth: statistics rejected", resp, 401)

    # `?public=true` is a way PAST the security chain for these two: the public matcher is
    # GET /api/plan/?*, and `?*` is any one segment - delete-preview and delete-status
    # included - so the chain permits them and TestPlanApi's isAdmin() is what refuses them.
    # The 401s above therefore do not prove these are unreachable; these do.
    resp = noauth_client.get(f"{base_url}api/plan/delete-preview",
                             params={"public": "true", "owner": "nobody",
                                     "owner_iss": "https://accounts.google.com"})
    runner.check_status("Unauth: bulk delete preview rejected as a public request too", resp, 403)

    resp = noauth_client.get(f"{base_url}api/plan/delete-status", params={"public": "true"})
    runner.check_status("Unauth: bulk delete status rejected as a public request too", resp, 403)

    # the statistics endpoint is not on the public matcher at all, so ?public=true is not
    # even a way past the chain: still the anonymous 401, never the controller's 403
    resp = noauth_client.get(f"{base_url}api/statistics/overview", params={"public": "true"})
    runner.check_status("Unauth: statistics rejected as a public request too", resp, 401)

    resp = noauth_client.get(f"{base_url}api/admin/settings/cmf-chile")
    runner.check_status("Unauth: server settings read rejected", resp, 401)

    resp = noauth_client.put(f"{base_url}api/admin/settings/cmf-chile", json={"clientId": "attacker"})
    runner.check_status("Unauth: server settings save rejected", resp, 401)

    # not on the public matcher either, so ?public=true cannot get past the chain
    resp = noauth_client.get(f"{base_url}api/admin/settings/cmf-chile", params={"public": "true"})
    runner.check_status("Unauth: server settings read rejected as a public request too", resp, 401)

    # filter-options rides the same matcher, and is deliberately left there: it answers with
    # the plan REGISTRY - family names, plan names and variant values, the same material
    # /api/plan/available carries - and with nothing about anybody's data. Pinned so that
    # stays a decision rather than an accident, body and all.
    resp = noauth_client.get(f"{base_url}api/plan/filter-options")
    runner.check_status("Unauth: filter options need authentication", resp, 401)

    resp = noauth_client.get(f"{base_url}api/plan/filter-options", params={"public": "true"})
    options = resp.json() if resp.status_code == 200 else {}
    runner.check("Unauth: filter options are public, and are registry data only",
                 resp.status_code == 200 and set(options) == {"families", "plans", "variants"},
                 f"HTTP {resp.status_code}, keys={sorted(options)}")

    resp = noauth_client.get(f"{base_url}api/favorite-plans")
    runner.check_status("Unauth: favorite plans list rejected", resp, 401)

    resp = noauth_client.post(f"{base_url}api/favorite-plans",
                              content=json.dumps({"plan": plan_name}),
                              headers={"Content-Type": "application/json"})
    runner.check_status("Unauth: add favorite plan rejected", resp, 401)

    resp = noauth_client.delete(f"{base_url}api/favorite-plans/{plan_name}")
    runner.check_status("Unauth: remove favorite plan rejected", resp, 401)

    noauth_client.close()

    # ===================================================================
    # 4. PUBLIC ACCESS
    # ===================================================================
    print("\n--- 4. Public access ---")
    pub_client = httpx.Client(verify=verify_ssl, timeout=20)

    resp = pub_client.get(f"{base_url}api/plan/{plan_id}?public=true")
    runner.check_status("Public: published plan visible", resp, 200)

    resp = pub_client.get(f"{base_url}api/log/{test_id}?public=true")
    runner.check_status("Public: published test log visible", resp, 200)

    resp = pub_client.get(f"{base_url}api/plan/{other_plan_id}?public=true")
    runner.check_status("Public: unpublished plan not visible", resp, 404)

    resp = pub_client.get(f"{base_url}plan-detail.html?plan={plan_id}&public=true")
    runner.check_status("Public: published plan-detail page accessible", resp, 200)

    # Only the JSON-only export endpoints (/api/log/export/?* and
    # /api/plan/export/?*) are in the public matcher. The html-zip variants
    # /api/{plan,log}/exporthtml/?* require auth regardless of ?public=true,
    # by design — the UI hides their download buttons in public-mode views so
    # this 401 should never be reached from the rendered pages.
    resp = pub_client.get(f"{base_url}api/plan/exporthtml/{plan_id}?public=true")
    runner.check_status("Public: plan/exporthtml needs auth even with ?public", resp, 401)

    resp = pub_client.get(f"{base_url}api/log/exporthtml/{test_id}?public=true")
    runner.check_status("Public: log/exporthtml needs auth even with ?public", resp, 401)

    # Unlike the log export, the Playwright trace of a published test stays private: it holds
    # screenshots and DOM snapshots of every page the scripted browser visited, the login form
    # with the configured credentials included. There is no ?public variant of it at all.
    check_traces_status("Public: published test traces need auth even with ?public", pub_client, test_id, 401, query="?public=true")

    resp = pub_client.get(f"{base_url}api/log/export/{test_id}?public=true")
    assert_valid_export_zip(runner, "Public: can export published test zip", resp, [test_id])

    resp = pub_client.get(f"{base_url}api/log/export/{other_test_id}?public=true")
    runner.check_status("Public: cannot export unpublished test zip", resp, 404)

    # /api/plan/export/{id} zip: public for a published plan, denied without ?public
    resp = pub_client.get(f"{base_url}api/plan/export/{plan_id}?public=true")
    assert_valid_export_zip(runner, "Public: can export published plan zip", resp, [test_id])

    resp = pub_client.get(f"{base_url}api/plan/export/{plan_id}")
    runner.check_status("Public: plan/export without ?public requires auth", resp, 401)

    # the public LIST endpoints must return only published results: assert every returned row
    # carries a publish level, which is pagination-independent (a leak would surface an
    # unpublished row here). The lists are non-empty because we just published a plan and test.
    resp = pub_client.get(f"{base_url}api/plan?public=true")
    rows = resp.json().get("data", []) if resp.status_code == 200 else []
    runner.check("Public: plan list returns only published plans",
                 resp.status_code == 200 and len(rows) > 0
                 and all(r.get("publish") in ("summary", "everything") for r in rows),
                 f"HTTP {resp.status_code}, {len(rows)} rows")

    resp = pub_client.get(f"{base_url}api/log?public=true")
    rows = resp.json().get("data", []) if resp.status_code == 200 else []
    runner.check("Public: test log list returns only published tests",
                 resp.status_code == 200 and len(rows) > 0
                 and all(r.get("publish") in ("summary", "everything") for r in rows),
                 f"HTTP {resp.status_code}, {len(rows)} rows")

    # Without ?public=true, published plan still requires auth
    resp = pub_client.get(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Public: plan without ?public requires auth", resp, 401)

    resp = pub_client.get(f"{base_url}api/plan/exporthtml/{plan_id}")
    runner.check_status("Public: export without ?public requires auth", resp, 401)

    resp = pub_client.get(f"{base_url}api/log/exporthtml/{test_id}")
    runner.check_status("Public: log/exporthtml without ?public requires auth", resp, 401)

    resp = pub_client.get(f"{base_url}api/log/export/{test_id}")
    runner.check_status("Public: log/export without ?public requires auth", resp, 401)

    check_traces_status("Public: test traces require auth", pub_client, test_id, 401)

    resp = pub_client.post(f"{base_url}api/info/{test_id}/publish",
                           content=json.dumps({"publish": "summary"}),
                           headers={"Content-Type": "application/json"})
    runner.check_status("Public: unauth cannot publish test", resp, 401)

    pub_client.close()

    # ===================================================================
    # 4b. PLAN EXPORT — owner path
    # ===================================================================
    # Smoke test for the bulk-load path in LogApi.exportPlanAsZip when the
    # caller owns the plan (the path every CI test job exercises). Asserts
    # the response is a well-formed zip containing the expected test logs.
    print("\n--- 4b. Plan export (owner) ---")
    resp = owner_client.get(f"{base_url}api/plan/exporthtml/{plan_id}")
    assert_valid_export_zip(runner, "Export: owner can export own plan", resp, [test_id])

    resp = owner_client.get(f"{base_url}api/plan/exporthtml/does-not-exist")
    runner.check_status("Export: missing plan id returns 404", resp, 404)

    resp = owner_client.get(f"{base_url}api/log/exporthtml/{test_id}")
    assert_valid_export_zip(runner, "Export: owner can export own test html", resp, [test_id])

    resp = owner_client.get(f"{base_url}api/log/export/{test_id}")
    assert_valid_export_zip(runner, "Export: owner can export own test zip", resp, [test_id])

    resp = owner_client.get(f"{base_url}api/plan/export/{plan_id}")
    assert_valid_export_zip(runner, "Export: owner can export own plan zip", resp, [test_id])

    resp = owner_client.get(f"{base_url}api/log/exporthtml/does-not-exist")
    runner.check_status("Export: missing test id html returns 404", resp, 404)

    resp = owner_client.get(f"{base_url}api/log/export/does-not-exist")
    runner.check_status("Export: missing test id zip returns 404", resp, 404)

    # ===================================================================
    # 4c. PER-TEST PUBLISH (/api/info/{id}/publish)
    # ===================================================================
    # other_test_id was created against an unpublished plan, so it starts
    # with publish=null. Admin can change its publish level via this
    # endpoint without going through /plan/{id}/publish.
    print("\n--- 4c. Per-test publish ---")
    resp = owner_client.post(f"{base_url}api/info/{other_test_id}/publish",
                             content=json.dumps({"publish": "summary"}),
                             headers={"Content-Type": "application/json"})
    runner.check_status("Publish: owner can publish test as summary", resp, 200)

    if resp.status_code == 200:
        # Confirm the change is observable to public callers.
        check_client = httpx.Client(verify=verify_ssl, timeout=20)
        resp = check_client.get(f"{base_url}api/info/{other_test_id}?public=true")
        runner.check_status("Publish: published test now visible publicly", resp, 200)
        check_client.close()

    resp = owner_client.post(f"{base_url}api/info/{other_test_id}/publish",
                             content=json.dumps({"publish": "everything"}),
                             headers={"Content-Type": "application/json"})
    runner.check_status("Publish: owner can raise level to everything", resp, 200)

    resp = owner_client.post(f"{base_url}api/info/{other_test_id}/publish",
                             content=json.dumps({"publish": "garbage-value"}),
                             headers={"Content-Type": "application/json"})
    runner.check_status_in("Publish: invalid publish value rejected", resp, {400, 403})

    resp = owner_client.post(f"{base_url}api/info/{other_test_id}/publish",
                             content=json.dumps({}),
                             headers={"Content-Type": "application/json"})
    runner.check_status("Publish: missing publish field rejected", resp, 400)

    # non-admins may only raise the publish level, never lower it
    resp = owner_client.post(f"{base_url}api/info/{other_test_id}/publish",
                             content=json.dumps({"publish": "summary"}),
                             headers={"Content-Type": "application/json"})
    runner.check_status("Publish: non-admin cannot lower publish level", resp, 403)

    # ===================================================================
    # 4c2. LATEST-RUN STATUS ON /api/plan/{id}
    # ===================================================================
    # Each module of the plan response carries the status and result of its
    # latest run. A run started after the plan was published is not itself
    # published, so the public view must give that module neither (both null),
    # exactly as /api/info/{id}?public=true would answer 404 for it.
    print("\n--- 4c2. Latest-run status on the plan ---")
    run_plan_id, run_module = create_test_plan(owner_client, base_url, plan_name, config)
    run_first_id = create_test_from_plan(owner_client, base_url, run_plan_id, run_module)
    wait_for_test_finished(owner_client, base_url, run_first_id, label="first run")
    resp = owner_client.post(f"{base_url}api/plan/{run_plan_id}/publish",
                             content=json.dumps({"publish": "everything"}),
                             headers={"Content-Type": "application/json"})
    runner.check_status("Latest run: owner can publish the plan", resp, 200)

    def latest_run_module(resp):
        if resp.status_code != 200:
            return {}
        return next((m for m in resp.json().get("modules", [])
                     if m.get("testModule") == run_module), {})

    check_client = httpx.Client(verify=verify_ssl, timeout=20)
    resp = check_client.get(f"{base_url}api/plan/{run_plan_id}?public=true")
    mod = latest_run_module(resp)
    runner.check("Latest run: public view shows a published run's status",
                 bool(mod.get("status")),
                 f"HTTP {resp.status_code}, module {mod}")

    run_second_id = create_test_from_plan(owner_client, base_url, run_plan_id, run_module)
    wait_for_test_finished(owner_client, base_url, run_second_id, label="second run")

    resp = owner_client.get(f"{base_url}api/plan/{run_plan_id}")
    mod = latest_run_module(resp)
    runner.check("Latest run: owner sees the status of the latest run",
                 mod.get("instances", [None])[-1] == run_second_id and bool(mod.get("status")),
                 f"HTTP {resp.status_code}, module {mod}")

    resp = check_client.get(f"{base_url}api/plan/{run_plan_id}?public=true")
    mod = latest_run_module(resp)
    runner.check("Latest run: public view hides the status of an unpublished run",
                 resp.status_code == 200 and mod.get("instances", [None])[-1] == run_second_id
                 and mod.get("status") is None and mod.get("result") is None,
                 f"HTTP {resp.status_code}, module {mod}")
    check_client.close()

    # ===================================================================
    # 4c3. FINDING IMAGES (/api/plan/{id}/findings/{entryId}/image)
    # ===================================================================
    # Serves the image of an IMAGE finding. Reachable by whoever may read the
    # plan, and only for an entry of one of that plan's latest runs: asking
    # through a plan the entry does not belong to must look like it does not
    # exist.
    print("\n--- 4c3. Finding images ---")
    pixel = ("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGA"
             "hKmMIQAAAABJRU5ErkJggg==")
    img_plan_id, img_module = create_test_plan(owner_client, base_url, plan_name, config)
    img_test_id = create_test_from_plan(owner_client, base_url, img_plan_id, img_module)
    wait_for_test_finished(owner_client, base_url, img_test_id, label="image test")
    resp = owner_client.post(f"{base_url}api/log/{img_test_id}/images",
                             content=f"data:image/png;base64,{pixel}",
                             headers={"Content-Type": "text/plain"})
    runner.check_status("Finding image: owner can upload an image", resp, 200)
    img_entry_id = resp.json().get("_id") if resp.status_code == 200 else UNKNOWN_TEST_ID
    img_path = f"api/plan/{img_plan_id}/findings/{img_entry_id}/image"

    resp = owner_client.get(f"{base_url}api/plan/{img_plan_id}/findings")
    kinds = {e: f["kind"] for f in resp.json().get("findings", [])
             for o in f["occurrences"] for e in o["entryIds"]} if resp.status_code == 200 else {}
    runner.check("Finding image: the upload is listed as an IMAGE finding",
                 kinds.get(img_entry_id) == "IMAGE", f"HTTP {resp.status_code}, {kinds}")

    resp = owner_client.get(f"{base_url}{img_path}")
    runner.check("Finding image: owner gets the image itself",
                 resp.status_code == 200 and resp.headers.get("content-type") == "image/png"
                 and resp.content == base64.b64decode(pixel),
                 f"HTTP {resp.status_code}, {resp.headers.get('content-type')}, {len(resp.content)} bytes")

    resp = owner_client.get(f"{base_url}api/plan/{plan_id}/findings/{img_entry_id}/image")
    runner.check_status("Finding image: not served through a plan it does not belong to", resp, 404)

    resp = owner_client.get(f"{base_url}api/plan/{img_plan_id}/findings/{UNKNOWN_TEST_ID}/image")
    runner.check_status("Finding image: unknown entry gives 404", resp, 404)

    resp = unauthenticated_get(base_url, img_path, verify_ssl)
    runner.check_status("Finding image: unauthenticated rejected", resp, 401)
    resp = unauthenticated_get(base_url, img_path, verify_ssl, params={"public": "true"})
    runner.check_status("Finding image: unauthenticated rejected even with ?public", resp, 401)

    img_plan_jwt = generate_plan_share_link(owner_client, base_url, img_plan_id)
    img_share = authenticate_private_link(base_url, img_plan_jwt, verify_ssl)
    resp = img_share.get(f"{base_url}{img_path}")
    runner.check_status("Finding image: plan share can view an image of the shared plan", resp, 200)
    # the shared plan is img_plan_id; reaching for the entry through another
    # plan of the same owner, or for that plan at all, must find nothing
    resp = img_share.get(f"{base_url}api/plan/{plan_id}/findings/{img_entry_id}/image")
    runner.check_status("Finding image: plan share cannot reach through another plan", resp, 404)
    img_share.close()

    # the same share JWT sent as a Bearer token takes the same route
    img_bearer = bearer_client(base_url, img_plan_jwt, verify_ssl)
    resp = img_bearer.get(f"{base_url}{img_path}")
    runner.check_status("Finding image: plan JWT Bearer can view an image of the shared plan", resp, 200)
    resp = img_bearer.get(f"{base_url}api/plan/{plan_id}/findings/{img_entry_id}/image")
    runner.check_status("Finding image: plan JWT Bearer cannot reach through another plan", resp, 404)

    if token_2:
        user_b = second_user_client()
        resp = user_b.get(f"{base_url}{img_path}")
        runner.check_status("Finding image: another user gets the same 404 as for no image", resp, 404)
        user_b.close()

    # The captured-response endpoint takes the same route to an entry. Only the
    # browser automation writes such entries, so there is none to fetch here;
    # the refusals are what can be checked.
    resp_path = f"api/plan/{img_plan_id}/findings/{img_entry_id}/response"
    resp = owner_client.get(f"{base_url}{resp_path}")
    runner.check_status("Finding response: an image entry is not a captured response", resp, 404)
    resp = owner_client.get(f"{base_url}api/plan/{img_plan_id}/findings/{UNKNOWN_TEST_ID}/response")
    runner.check_status("Finding response: unknown entry gives 404", resp, 404)
    resp = unauthenticated_get(base_url, resp_path, verify_ssl)
    runner.check_status("Finding response: unauthenticated rejected", resp, 401)
    resp = img_bearer.get(f"{base_url}{resp_path}")
    runner.check_status("Finding response: plan JWT Bearer gets 404 for an image entry", resp, 404)
    img_bearer.close()
    if token_2:
        user_b = second_user_client()
        resp = user_b.get(f"{base_url}{resp_path}")
        runner.check_status("Finding response: another user gets 404", resp, 404)
        user_b.close()

    # ===================================================================
    # 4d. PLAN DELETION & EVENT_LOG CASCADE
    # ===================================================================
    # Deleting a plan must remove the plan, its tests AND their EVENT_LOG
    # entries. The log delete silently matched nothing for non-admin users
    # until the owner/testOwner field fix, orphaning every log entry.
    # /api/log/{id} reads EVENT_LOG directly (no TEST_INFO gating), so
    # orphans stay visible to their owner after a broken delete - making
    # the post-delete log check a true discriminator for the cascade.
    print("\n--- 4d. Plan deletion & EVENT_LOG cascade ---")

    del_plan_id, del_module = create_test_plan(owner_client, base_url, plan_name, config)
    del_test_id = create_test_from_plan(owner_client, base_url, del_plan_id, del_module)

    # a still-running test keeps writing log entries, which would race the counts below
    wait_for_test_finished(owner_client, base_url, del_test_id)

    resp = owner_client.get(f"{base_url}api/log/{del_test_id}")
    runner.check_status("Delete: owner can read log entries before delete", resp, 200)
    entries_before = _json_len(resp)
    runner.check("Delete: test has log entries before delete", entries_before > 0,
                 f"got {entries_before} entries")

    if token_2:
        user_b = second_user_client()

        resp = user_b.get(f"{base_url}api/currentuser")
        runner.check_status("Delete: second user's token is accepted", resp, 200)

        resp = user_b.get(f"{base_url}api/plan/{del_plan_id}")
        runner.check_status("Delete: another user cannot see the plan", resp, 404)

        resp = user_b.get(f"{base_url}api/log/{del_test_id}")
        n = _json_len(resp)
        runner.check("Delete: another user sees no log entries",
                     resp.status_code == 200 and n == 0,
                     f"HTTP {resp.status_code}, {n} entries")

        resp = user_b.delete(f"{base_url}api/plan/{del_plan_id}")
        runner.check_status("Delete: another user cannot delete the plan", resp, 404)

        resp = owner_client.get(f"{base_url}api/plan/{del_plan_id}")
        runner.check_status("Delete: plan still present after another user's attempt", resp, 200)

        resp = owner_client.get(f"{base_url}api/log/{del_test_id}")
        n = _json_len(resp)
        runner.check("Delete: log entries still present after another user's attempt",
                     resp.status_code == 200 and n > 0,
                     f"HTTP {resp.status_code}, {n} entries")

        user_b.close()
    else:
        print("  NOTE: CONFORMANCE_TOKEN_2 not set; skipping second-user delete checks")

    resp = owner_client.delete(f"{base_url}api/plan/{del_plan_id}")
    runner.check_status("Delete: owner can delete their own plan", resp, 204)

    resp = owner_client.get(f"{base_url}api/plan/{del_plan_id}")
    runner.check_status("Delete: plan is gone after delete", resp, 404)

    resp = owner_client.get(f"{base_url}api/info/{del_test_id}")
    runner.check_status("Delete: test info is gone after delete", resp, 404)

    resp = owner_client.get(f"{base_url}api/log/{del_test_id}")
    n = _json_len(resp)
    runner.check("Delete: no orphaned EVENT_LOG entries after delete",
                 resp.status_code == 200 and n == 0,
                 f"HTTP {resp.status_code}, {n} entries")

    resp = owner_client.delete(f"{base_url}api/plan/{del_plan_id}")
    runner.check_status("Delete: deleting an already-deleted plan returns 404", resp, 404)

    # ===================================================================
    # 4e. CROSS-USER ISOLATION (two full users)
    # ===================================================================
    # Share-link principals are rejected by the URL allowlist layer before the
    # controllers run; a second full ROLE_USER passes the same filter chain as
    # the owner, so these checks exercise the owner-scoping in the service/DB
    # layer itself.
    print("\n--- 4e. Cross-user isolation (two full users) ---")

    if token_2:
        user_b = second_user_client()

        iso_plan_id, iso_module = create_test_plan(owner_client, base_url, plan_name, config)
        iso_test_id = create_test_from_plan(owner_client, base_url, iso_plan_id, iso_module)
        wait_for_test_finished(owner_client, base_url, iso_test_id)

        resp = user_b.get(f"{base_url}api/info/{iso_test_id}")
        runner.check_status("Isolation: cannot read another user's test info", resp, 404)

        resp = user_b.get(f"{base_url}api/plan")
        ids = _row_ids(resp)
        runner.check("Isolation: plan listing excludes another user's plan",
                     resp.status_code == 200 and ids is not None and iso_plan_id not in ids,
                     f"HTTP {resp.status_code}, ids={ids}")

        resp = user_b.get(f"{base_url}api/log")
        ids = _row_ids(resp)
        runner.check("Isolation: test listing excludes another user's test",
                     resp.status_code == 200 and ids is not None and iso_test_id not in ids,
                     f"HTTP {resp.status_code}, ids={ids}")

        resp = user_b.get(f"{base_url}api/log/export/{iso_test_id}")
        runner.check_status("Isolation: cannot export another user's test log", resp, 404)

        resp = user_b.get(f"{base_url}api/plan/exporthtml/{iso_plan_id}")
        runner.check_status("Isolation: cannot export another user's plan html", resp, 404)

        # The test plan fails against example.com, so the owner's findings are not
        # empty; another user gets the same 404 as for a plan that does not exist.
        resp = owner_client.get(f"{base_url}api/plan/{iso_plan_id}/findings")
        findings = resp.json().get("findings", []) if resp.status_code == 200 else []
        runner.check("Isolation: owner sees the findings of their own plan",
                     len(findings) > 0
                     and all(o.get("testId") == iso_test_id for f in findings for o in f["occurrences"])
                     and all(f.get("kind") in ("FAILURE", "WARNING", "IMAGE", "RESPONSE") for f in findings),
                     f"HTTP {resp.status_code}, {len(findings)} findings")

        resp = user_b.get(f"{base_url}api/plan/{iso_plan_id}/findings")
        runner.check_status("Isolation: cannot read another user's plan findings", resp, 404)

        resp = user_b.get(f"{base_url}api/plan/{UNKNOWN_TEST_ID}/findings")
        runner.check_status("Isolation: unknown plan findings give the same 404", resp, 404)

        resp = user_b.post(f"{base_url}api/plan/{iso_plan_id}/share", params={"exp": "1"})
        runner.check_status("Isolation: cannot share another user's plan", resp, 404)

        resp = user_b.post(f"{base_url}api/info/{iso_test_id}/share", params={"exp": "1"})
        runner.check_status("Isolation: cannot share another user's test", resp, 404)

        resp = user_b.post(f"{base_url}api/plan/{iso_plan_id}/publish",
                           content=json.dumps({"publish": "everything"}),
                           headers={"Content-Type": "application/json"})
        runner.check_status("Isolation: cannot publish another user's plan", resp, 403)

        resp = user_b.post(f"{base_url}api/info/{iso_test_id}/publish",
                           content=json.dumps({"publish": "everything"}),
                           headers={"Content-Type": "application/json"})
        runner.check_status("Isolation: cannot publish another user's test", resp, 403)

        resp = user_b.post(f"{base_url}api/plan/{iso_plan_id}/makemutable", data={"unused": "1"})
        runner.check_status("Isolation: cannot make another user's plan mutable", resp, 403)

        # regression: this NPE'd into a 500 before createTest null-checked the plan lookup
        resp = user_b.post(f"{base_url}api/runner", params={"test": iso_module, "plan": iso_plan_id})
        runner.check_status("Isolation: cannot create a test on another user's plan", resp, 404)

        resp = user_b.get(f"{base_url}api/runner/{iso_test_id}")
        runner.check_status("Isolation: cannot read another user's runner state", resp, 404)

        resp = user_b.get(f"{base_url}api/runner/{iso_test_id}/wait-state",
                          params={"states": "FINISHED", "timeoutMs": 1})
        runner.check_status("Isolation: cannot wait on another user's test", resp, 404)

        resp = user_b.get(f"{base_url}api/log/{iso_test_id}/images")
        runner.check_status("Isolation: cannot list another user's test images", resp, 403)

        resp = user_b.post(f"{base_url}api/log/{iso_test_id}/images/placeholder1",
                           content=TINY_PNG_DATA_URI, headers={"Content-Type": "text/plain"})
        runner.check_status("Isolation: cannot upload an image to another user's test placeholder", resp, 403)

        # The same 404 as for an unknown test, so that the test's existence does not leak
        check_traces_status("Isolation: cannot reach another user's test traces", user_b, iso_test_id, 404)

        user_b.close()
    else:
        print("  NOTE: CONFORMANCE_TOKEN_2 not set; skipping cross-user isolation checks")

    check_traces_status("Trace: unknown test is 404", owner_client, "nonexistenttestid", 404)

    # Whether a test has traces depends on the engine and trace settings the server runs with,
    # so the owner's access is tested with a trace placed in the server's traces directory
    # (CONFORMANCE_TRACES_DIR, that directory as this script sees it), as the trace of visit 2.
    traces_dir = os.environ.get("CONFORMANCE_TRACES_DIR")
    if traces_dir:
        trace_plan_id, trace_module = create_test_plan(owner_client, base_url, plan_name, config)
        trace_test_id = create_test_from_plan(owner_client, base_url, trace_plan_id, trace_module)
        wait_for_test_finished(owner_client, base_url, trace_test_id)

        seeded = io.BytesIO()
        with zipfile.ZipFile(seeded, "w") as archive:
            archive.writestr("trace.trace", "seeded by run-security-tests.py")
        test_traces_dir = os.path.join(traces_dir, trace_test_id)
        os.makedirs(test_traces_dir, exist_ok=True)
        with open(os.path.join(test_traces_dir, "2.zip"), "wb") as f:
            f.write(seeded.getvalue())
        try:
            resp = owner_client.get(f"{base_url}api/log/{trace_test_id}/traces")
            runner.check_status("Trace: owner can list their test's traces", resp, 200)
            runner.check("Trace: the list has the recorded visit and its size",
                         resp.status_code == 200
                         and resp.json() == [{"visit": 2, "size": len(seeded.getvalue())}],
                         f"body={resp.text[:200]}")

            resp = owner_client.get(f"{base_url}api/log/{trace_test_id}/traces/2")
            runner.check_status("Trace: owner can download the trace of a visit", resp, 200)
            runner.check("Trace: download is the recorded zip",
                         resp.headers.get("content-type", "").startswith("application/zip")
                         and resp.content == seeded.getvalue(),
                         f"content-type={resp.headers.get('content-type')} length={len(resp.content)}")

            resp = owner_client.get(f"{base_url}api/log/{trace_test_id}/traces/1")
            runner.check_status("Trace: a visit without a recorded trace is 404", resp, 404)
        finally:
            shutil.rmtree(test_traces_dir, ignore_errors=True)

        resp = owner_client.get(f"{base_url}api/log/{trace_test_id}/traces")
        runner.check("Trace: owner's test without traces lists none",
                     resp.status_code == 200 and resp.json() == [],
                     f"HTTP {resp.status_code} body={resp.text[:200]}")
    else:
        print("  NOTE: CONFORMANCE_TRACES_DIR not set; skipping the trace list and download checks")

    # ===================================================================
    # 4f. CERTIFICATION PACKAGE & IMMUTABLE PLANS
    # ===================================================================
    # 'Prepare certification package' publishes the plan and marks it
    # immutable - the only API route to an immutable plan. Certification
    # refuses plans with failed/incomplete tests, so to get a passing test we
    # start a client test (the suite acting as OP) and point a config plan's
    # discovery check at the suite's own discovery endpoint.
    print("\n--- 4f. Certification package & immutable plans ---")

    op_alias = "security-test-cert-op"
    op_config = json.dumps({
        "alias": op_alias,
        "description": "security-test OP for certification checks",
        "client": {"client_id": "cl1", "client_secret": "clsecret", "scope": "openid",
                   "redirect_uri": "http://localhost:44444/", "client_name": "cli"},
    })
    op_variant = {"client_auth_type": "client_secret_basic", "response_type": "code",
                  "response_mode": "default", "request_type": "plain_http_request",
                  "client_registration": "dynamic_client"}
    op_plan_id, op_module = create_test_plan(owner_client, base_url, "oidcc-client-test-plan",
                                             op_config, variant=op_variant)
    op_test_id = create_test_from_plan(owner_client, base_url, op_plan_id, op_module)

    # creating only configures the module; it must be started to go WAITING and expose the OP
    resp = owner_client.post(f"{base_url}api/runner/{op_test_id}")
    runner.check_status("Certification: helper OP test started", resp, 200)

    # the start is asynchronous; wait server-side until the OP is WAITING. Do NOT poll
    # the OP's public endpoints for this - a front-channel request arriving before the
    # module is WAITING fails the client test.
    op_discovery_url = f"{base_url}test/a/{op_alias}/.well-known/openid-configuration"
    resp = owner_client.get(f"{base_url}api/runner/{op_test_id}/wait-state",
                            params={"states": "WAITING", "timeoutMs": 30000})
    op_ready = resp.status_code == 200 and resp.json().get("state") == "WAITING"
    runner.check("Certification: helper OP reached WAITING",
                 op_ready, f"HTTP {resp.status_code}, {resp.text[:120]}")
    if not op_ready:
        dump_failing_conditions(owner_client, base_url, op_test_id)

    # the OP test is now a live WAITING (in-memory) test: use it to cover the running-test
    # endpoints, which are owner-scoped inside TestRunnerSupport rather than at the URL layer
    if op_ready:
        resp = owner_client.get(f"{base_url}api/runner/running")
        runner.check("Running: owner's running list includes their test",
                     resp.status_code == 200 and op_test_id in resp.json(),
                     f"HTTP {resp.status_code}, {resp.text[:120]}")

        if token_2:
            user_b = second_user_client()

            resp = user_b.get(f"{base_url}api/runner/running")
            runner.check("Running: another user's running list excludes it",
                         resp.status_code == 200 and op_test_id not in resp.json(),
                         f"HTTP {resp.status_code}, {resp.text[:120]}")

            resp = user_b.post(f"{base_url}api/runner/{op_test_id}")
            runner.check_status("Running: another user cannot start the test", resp, 404)

            resp = user_b.delete(f"{base_url}api/runner/{op_test_id}")
            runner.check_status("Running: another user cannot cancel the test", resp, 404)

            resp = owner_client.get(f"{base_url}api/runner/running")
            runner.check("Running: test still running after another user's attempts",
                         resp.status_code == 200 and op_test_id in resp.json(),
                         f"HTTP {resp.status_code}")

            user_b.close()

    # Owner success for the placeholder upload, on a test that is really waiting for one: a
    # server test against the helper OP with no browser automation leaves the authorization
    # URL to the user and waits for a screenshot of the error page. The upload must be
    # accepted and must finish the test at once, with result REVIEW. The watcher's own check
    # runs 30 seconds after the wait starts, so allowing 3 seconds for the finish only passes
    # if the upload woke the watcher.
    if op_ready:
        ph_config = json.dumps({
            "description": "security-test placeholder upload",
            "server": {"discoveryUrl": op_discovery_url},
            "client": {"client_id": "cl1", "client_secret": "clsecret"},
        })
        ph_variant = {"server_metadata": "discovery", "client_registration": "static_client"}
        ph_plan_id, _ = create_test_plan(owner_client, base_url, "oidcc-basic-certification-test-plan",
                                         ph_config, variant=ph_variant)
        ph_test_id = create_test_from_plan(owner_client, base_url, ph_plan_id, "oidcc-response-type-missing")
        resp = owner_client.get(f"{base_url}api/runner/{ph_test_id}/wait-state",
                                params={"states": "WAITING", "timeoutMs": 30000})
        ph_waiting = resp.status_code == 200 and resp.json().get("state") == "WAITING"
        runner.check("Placeholder upload: test is waiting for a screenshot",
                     ph_waiting, f"HTTP {resp.status_code}, {resp.text[:120]}")
        if not ph_waiting:
            dump_failing_conditions(owner_client, base_url, ph_test_id)

        resp = owner_client.get(f"{base_url}api/log/{ph_test_id}")
        placeholders = [e["upload"] for e in (resp.json() if resp.status_code == 200 else [])
                        if e.get("upload")]
        runner.check("Placeholder upload: log has exactly one unfilled placeholder",
                     len(placeholders) == 1, f"HTTP {resp.status_code}, placeholders {placeholders}")

        if ph_waiting and len(placeholders) == 1:
            resp = owner_client.post(f"{base_url}api/log/{ph_test_id}/images/{placeholders[0]}",
                                     content=TINY_PNG_DATA_URI, headers={"Content-Type": "text/plain"})
            runner.check("Placeholder upload: owner can upload to their waiting test's placeholder",
                         resp.status_code == 200 and isinstance(resp.json(), dict)
                         and resp.json().get("img") == TINY_PNG_DATA_URI,
                         f"HTTP {resp.status_code}, {resp.text[:120]}")

            resp = owner_client.get(f"{base_url}api/runner/{ph_test_id}/wait-state",
                                    params={"states": "FINISHED", "timeoutMs": 3000})
            runner.check("Placeholder upload: test finishes as soon as the placeholder is filled",
                         resp.status_code == 200 and resp.json().get("state") == "FINISHED",
                         f"HTTP {resp.status_code}, {resp.text[:120]}")

            resp = owner_client.get(f"{base_url}api/info/{ph_test_id}")
            runner.check("Placeholder upload: finished test has result REVIEW",
                         resp.status_code == 200 and resp.json().get("result") == "REVIEW",
                         f"HTTP {resp.status_code}, result={resp.json().get('result') if resp.status_code == 200 else None}")

    cert_config = json.dumps({
        "description": "security-test certification plan",
        "server": {"discoveryUrl": op_discovery_url},
    })
    cert_plan_id, cert_module = create_test_plan(owner_client, base_url, plan_name, cert_config)
    cert_test_id = create_test_from_plan(owner_client, base_url, cert_plan_id, cert_module)
    wait_for_test_finished(owner_client, base_url, cert_test_id, label="certification test")

    resp = owner_client.get(f"{base_url}api/info/{cert_test_id}")
    cert_result = resp.json().get("result") if resp.status_code == 200 else None
    runner.check("Certification: discovery test against the suite's own OP passes",
                 cert_result in ("PASSED", "WARNING", "REVIEW"),
                 f"result={cert_result}")
    if cert_result not in ("PASSED", "WARNING", "REVIEW"):
        dump_failing_conditions(owner_client, base_url, cert_test_id)

    # owner_client pins Content-Type: application/json, which would override the
    # multipart/form encodings on these requests (httpx keeps explicit client headers),
    # so form and multipart calls go through a client that only sets Authorization
    owner_form = bearer_client(base_url, token, verify_ssl)

    # multipart with an unrelated field: clientSideData stays absent (only needed for RP tests)
    resp = owner_form.post(f"{base_url}api/plan/{cert_plan_id}/certificationpackage",
                           files={"ignored": ("ignored.txt", b"x")})
    runner.check_status("Certification: owner can prepare certification package", resp, 200)

    resp = owner_client.get(f"{base_url}api/plan/{cert_plan_id}")
    cert_immutable = resp.json().get("immutable") if resp.status_code == 200 else None
    runner.check("Certification: plan is now immutable",
                 resp.status_code == 200 and cert_immutable is True,
                 f"HTTP {resp.status_code}, immutable={cert_immutable}")

    # nobody but the owner may prepare a certification package (which publishes + freezes a plan)
    cert_pkg = f"{base_url}api/plan/{cert_plan_id}/certificationpackage"
    with httpx.Client(verify=verify_ssl, timeout=10) as c:
        resp = c.post(cert_pkg, files={"ignored": ("ignored.txt", b"x")})
    runner.check_status("Certification: unauthenticated cannot prepare package", resp, 401)
    if token_2:
        user_b = second_user_client()
        resp = user_b.post(cert_pkg, files={"ignored": ("ignored.txt", b"x")})
        # owner-scoped plan lookup returns null -> the 'invalid_plan_id' 422 path, no cross-user access
        runner.check_status("Certification: another user cannot prepare package", resp, 422)
        user_b.close()

    resp = owner_client.delete(f"{base_url}api/plan/{cert_plan_id}")
    runner.check_status("Certification: immutable plan cannot be deleted", resp, 405)

    resp = owner_client.post(f"{base_url}api/runner",
                             params={"test": cert_module, "plan": cert_plan_id})
    runner.check_status("Certification: cannot create new test on immutable plan", resp, 401)

    if token_2:
        user_b = second_user_client()
        resp = user_b.post(f"{base_url}api/plan/{cert_plan_id}/makemutable", data={"unused": "1"})
        runner.check_status("Certification: another user cannot make the plan mutable", resp, 403)
        user_b.close()

    # reverting immutability is admin-only, so even the owner is refused
    resp = owner_form.post(f"{base_url}api/plan/{cert_plan_id}/makemutable", data={"unused": "1"})
    runner.check_status("Certification: even the owner cannot make the plan mutable", resp, 403)
    owner_form.close()

    # stop-on-delete: the helper OP test is still WAITING (running). Deleting its plan must
    # stop the module, otherwise it would keep writing EVENT_LOG rows after its logs are
    # deleted and re-orphan them. The runner status is served from the in-memory module, so
    # it is still readable right after the plan (and TEST_INFO) are gone.
    resp = owner_client.get(f"{base_url}api/runner/{op_test_id}")
    updated_before = resp.json().get("updated") if resp.status_code == 200 else None
    runner.check("Stop-on-delete: helper OP is running before delete",
                 resp.status_code == 200 and updated_before is not None,
                 f"HTTP {resp.status_code}")

    resp = owner_client.delete(f"{base_url}api/plan/{op_plan_id}")
    runner.check_status("Stop-on-delete: can delete the plan of a running test", resp, 204)

    # stop() moves the module to INTERRUPTED, bumping its status-updated timestamp; had the
    # delete not stopped it, the still-WAITING module's timestamp would be unchanged. (The
    # runner status map exposes no 'status' field, so the timestamp is the observable here.)
    resp = owner_client.get(f"{base_url}api/runner/{op_test_id}")
    updated_after = resp.json().get("updated") if resp.status_code == 200 else None
    runner.check("Stop-on-delete: deleting the plan stopped the running module",
                 updated_after is not None and updated_after != updated_before,
                 f"before={updated_before}, after={updated_after}")

    # no re-orphaning: because the module was stopped BEFORE its logs were deleted, nothing
    # remains to read. A regression that stopped it after deleteTests would leave the stop
    # log here as an orphan, which the timestamp check above would not catch.
    resp = owner_client.get(f"{base_url}api/log/{op_test_id}")
    n = _json_len(resp)
    runner.check("Stop-on-delete: no orphaned log entries remain after delete",
                 resp.status_code == 200 and n == 0,
                 f"HTTP {resp.status_code}, {n} entries")

    resp = owner_client.get(f"{base_url}api/info/{op_test_id}")
    runner.check_status("Stop-on-delete: test info is gone after delete", resp, 404)

    # ===================================================================
    # 4g. METADATA & LISTING ENDPOINTS
    # ===================================================================
    print("\n--- 4g. Metadata & listing endpoints ---")

    # /info (list all) is intentionally disabled for performance
    resp = owner_client.get(f"{base_url}api/info")
    runner.check_status("Metadata: bulk test listing is disabled (400)", resp, 400)

    # /lastconfig returns the current user's most recent saved config. Creating a plan
    # saves its config, so two successive creates prove the endpoint returns the *latest*.
    marker_a = f"lastconfig-marker-A-{time.time()}"
    create_test_plan(owner_client, base_url, plan_name,
                     json.dumps({"description": marker_a,
                                 "server": {"discoveryUrl": "https://example.com/.well-known/openid-configuration"}}))
    resp = owner_client.get(f"{base_url}api/lastconfig")
    runner.check("Lastconfig: returns the just-saved config",
                 resp.status_code == 200 and marker_a in resp.text,
                 f"HTTP {resp.status_code}")

    marker_b = f"lastconfig-marker-B-{time.time()}"
    create_test_plan(owner_client, base_url, plan_name,
                     json.dumps({"description": marker_b,
                                 "server": {"discoveryUrl": "https://example.com/.well-known/openid-configuration"}}))
    resp = owner_client.get(f"{base_url}api/lastconfig")
    runner.check("Lastconfig: returns the latest config, not the previous one",
                 resp.status_code == 200 and marker_b in resp.text and marker_a not in resp.text,
                 f"HTTP {resp.status_code}")

    if token_2:
        user_b = second_user_client()
        resp = user_b.get(f"{base_url}api/lastconfig")
        runner.check("Lastconfig: does not leak another user's config",
                     resp.status_code == 200 and marker_a not in resp.text and marker_b not in resp.text,
                     f"HTTP {resp.status_code}")
        user_b.close()

    resp = unauthenticated_get(base_url, "api/lastconfig", verify_ssl)
    runner.check_status("Lastconfig: requires authentication", resp, 401)

    # plan metadata endpoints (authenticated, data-bearing)
    resp = owner_client.get(f"{base_url}api/plan/available")
    body = resp.json() if resp.status_code == 200 else None
    runner.check("Metadata: available plans list is non-empty",
                 isinstance(body, list) and len(body) > 0,
                 f"HTTP {resp.status_code}")

    resp = unauthenticated_get(base_url, "api/plan/available", verify_ssl)
    runner.check_status("Metadata: available plans requires authentication", resp, 401)

    # owner-success for the two endpoints otherwise only covered as denial cases
    resp = owner_client.get(f"{base_url}api/server")
    runner.check_status("Metadata: server info readable by an authenticated user", resp, 200)

    resp = owner_client.get(f"{base_url}api/runner/available")
    body = resp.json() if resp.status_code == 200 else None
    runner.check("Metadata: available test modules list is non-empty",
                 isinstance(body, list) and len(body) > 0,
                 f"HTTP {resp.status_code}")

    resp = owner_client.get(f"{base_url}api/plan/info/{plan_name}")
    runner.check("Metadata: plan info returns the requested plan",
                 resp.status_code == 200 and resp.json().get("planName") == plan_name,
                 f"HTTP {resp.status_code}, {resp.text[:120]}")

    resp = owner_client.get(f"{base_url}api/plan/info/this-plan-does-not-exist")
    runner.check_status("Metadata: unknown plan name returns 404", resp, 404)

    # the spec-link maps are public only with ?public — probe them unauthenticated to prove that
    for endpoint in ("spec_links", "spec_section_links"):
        resp = unauthenticated_get(base_url, f"api/ui/{endpoint}", verify_ssl, params={"public": "true"})
        body = resp.json() if resp.status_code == 200 else None
        runner.check(f"Metadata: {endpoint}?public is publicly reachable and returns a mapping",
                     isinstance(body, dict) and len(body) > 0,
                     f"HTTP {resp.status_code}")

        resp = unauthenticated_get(base_url, f"api/ui/{endpoint}", verify_ssl)
        runner.check_status(f"Metadata: {endpoint} without ?public is denied", resp, 401)

    # the mdoc IACA root is deliberately public: testers configure it as a trust anchor
    resp = unauthenticated_get(base_url, "mdoc-iaca-root.pem", verify_ssl)
    runner.check("Metadata: mdoc IACA root cert is publicly reachable as PEM",
                 resp.status_code == 200 and "BEGIN CERTIFICATE" in resp.text,
                 f"HTTP {resp.status_code}")

    # the IACA's CRL is public too: the suite's document signer certs name it as their
    # distribution point, so verifiers/wallets under test fetch it unauthenticated
    resp = unauthenticated_get(base_url, "mdoc-iaca.crl", verify_ssl)
    runner.check("Metadata: mdoc IACA CRL is publicly reachable as a DER CRL", is_der_crl(resp),
                 f"HTTP {resp.status_code} {resp.headers.get('content-type')}")

    # CRL distribution points are plain-http URLs by PKI convention, so the CRL is the one
    # resource RejectPlainHttpTrafficFilter lets through; everything else stays rejected
    http_base_url = os.environ.get("CONFORMANCE_SERVER_HTTP")
    if http_base_url:
        if not http_base_url.endswith("/"):
            http_base_url += "/"
        resp = unauthenticated_get(http_base_url, "mdoc-iaca.crl", verify_ssl)
        runner.check("Metadata: mdoc IACA CRL is reachable over plain http as a DER CRL", is_der_crl(resp),
                     f"HTTP {resp.status_code} {resp.headers.get('content-type')}")
        resp = unauthenticated_get(http_base_url, "mdoc-iaca-root.pem", verify_ssl)
        runner.check("Metadata: other paths are still rejected over plain http",
                     resp.status_code != 200, f"HTTP {resp.status_code}")
    else:
        print("  SKIP: CONFORMANCE_SERVER_HTTP not set; plain-http CRL route not checked")

    # ===================================================================
    # 4h. BULK PLAN DELETE (ADMIN ONLY)
    # ===================================================================
    # Only the denials can be proved here: an API token never carries ROLE_ADMIN
    # (ApiTokenAuthenticationProvider grants ROLE_USER, and TokenApi refuses to mint a token
    # for an admin at all), so this harness cannot reach the allowed path however it
    # authenticates. That half is covered by the Java session tests.
    print("\n--- 4h. Bulk plan delete (admin only) ---")

    # both halves of the account: a sub names one only within the issuer that minted it, and
    # this is the scope the delete runs on, so the server refuses a half pair outright
    bulk_owner = {"owner": user_info.get("sub", "nobody"),
                  "owner_iss": user_info.get("iss", "https://accounts.google.com")}
    bulk_params = {**bulk_owner, "confirm": "0"}

    resp = owner_client.request("DELETE", f"{base_url}api/plan", params=bulk_params)
    runner.check_status("Bulk delete: token user cannot delete plans in bulk", resp, 403)

    resp = owner_client.get(f"{base_url}api/plan/delete-preview", params=bulk_owner)
    runner.check_status("Bulk delete: token user cannot preview a bulk delete", resp, 403)

    resp = owner_client.get(f"{base_url}api/plan/filter-options")
    runner.check_status("Filter options: readable by any authenticated user", resp, 200)

    resp = owner_client.get(f"{base_url}api/plan/delete-status")
    runner.check_status("Bulk delete: token user cannot read the job status", resp, 403)

    resp = owner_client.post(f"{base_url}api/plan/delete-cancel")
    runner.check_status("Bulk delete: token user cannot cancel a job", resp, 403)

    # a private link user is denied everything outside its allowlist, and this is not in it
    bulk_pl_client = authenticate_private_link(base_url, plan_jwt, verify_ssl)
    resp = bulk_pl_client.request("DELETE", f"{base_url}api/plan", params=bulk_params)
    runner.check_status("Bulk delete: private link user cannot delete plans in bulk", resp, 403)
    bulk_pl_client.close()

    # none of that deleted anything
    resp = owner_client.get(f"{base_url}api/plan/{plan_id}")
    runner.check_status("Bulk delete: the plan is still there after every denial", resp, 200)

    # half an account is refused rather than half applied, on the listing and the delete
    # alike: a bare sub would mean "everyone with that sub, whoever logged them in"
    resp = owner_client.get(f"{base_url}api/plan", params={"owner": bulk_owner["owner"]})
    runner.check_status("Owner filter: a sub without its issuer is refused", resp, 400)

    resp = owner_client.get(f"{base_url}api/plan", params={"owner_iss": bulk_owner["owner_iss"]})
    runner.check_status("Owner filter: an issuer without a sub is refused", resp, 400)

    # the owner filter narrows a listing and can never widen it
    if token_2:
        user_b = second_user_client()
        resp = user_b.get(f"{base_url}api/plan", params=bulk_owner)
        ids = _row_ids(resp)
        runner.check("Bulk delete: ?owner= cannot list another user's plans",
                     resp.status_code == 200 and ids is not None and plan_id not in ids,
                     f"HTTP {resp.status_code}, ids={ids}")
        user_b.close()

    # ===================================================================
    # 4i. STATISTICS (ADMIN ONLY)
    # ===================================================================
    # GET /api/statistics/overview is listed on the API chain's matcher and the controller
    # makes the admin decision itself, as TokenApi does. As with the bulk delete, only the
    # denials can be proved here: an API token never carries ROLE_ADMIN.
    print("\n--- 4i. Statistics (admin only) ---")

    resp = owner_client.get(f"{base_url}api/statistics/overview")
    runner.check_status("Statistics: token user cannot read the overview", resp, 403)

    # refused before the parameter is looked at, so nothing is recomputed on a stranger's say-so
    resp = owner_client.get(f"{base_url}api/statistics/overview", params={"refresh": "true"})
    runner.check_status("Statistics: token user cannot force a recompute", resp, 403)

    if token_2:
        stats_user_b = second_user_client()
        resp = stats_user_b.get(f"{base_url}api/statistics/overview")
        runner.check_status("Statistics: second token user cannot read the overview", resp, 403)
        stats_user_b.close()

    # a private link user is denied everything outside its allowlist, and this is not in it
    stats_pl_client = authenticate_private_link(base_url, plan_jwt, verify_ssl)
    resp = stats_pl_client.get(f"{base_url}api/statistics/overview")
    runner.check_status("Statistics: private link user cannot read the overview", resp, 403)
    stats_pl_client.close()

    # nor is a share link JWT sent as a bearer token, for either kind of link
    stats_plan_bearer = bearer_client(base_url, plan_jwt, verify_ssl)
    resp = stats_plan_bearer.get(f"{base_url}api/statistics/overview")
    runner.check_status_in("Statistics: plan JWT bearer cannot read the overview", resp, {401, 403})
    stats_plan_bearer.close()
    stats_test_bearer = bearer_client(base_url, test_jwt, verify_ssl)
    resp = stats_test_bearer.get(f"{base_url}api/statistics/overview")
    runner.check_status_in("Statistics: test JWT bearer cannot read the overview", resp, {401, 403})
    stats_test_bearer.close()

    # /statistics.html is gated to ROLE_ADMIN on the OIDC chain. An anonymous request is sent
    # to login like any other page; the authenticated non-admin 403 needs a browser session,
    # which this harness cannot make (the page chain ignores bearer tokens), so only the
    # redirect is proved here.
    resp = unauthenticated_get(base_url, "statistics.html", verify_ssl)
    runner.check("Statistics: anonymous page request is sent to login",
                 resp.status_code == 302 and "login" in resp.headers.get("Location", ""),
                 f"HTTP {resp.status_code}, Location: {resp.headers.get('Location', 'none')}")

    # ===================================================================
    # 4j. SERVER SETTINGS (ADMIN ONLY)
    # ===================================================================
    # /api/admin/settings/** holds the operator's Chile CMF Directorio credentials. The controller
    # makes the admin decision itself; as with statistics only the denials can be proved here,
    # because an API token never carries ROLE_ADMIN. A refused save must not reach the store, so
    # each PUT sends a value that would be visible if it had been saved.
    print("\n--- 4j. Server settings (admin only) ---")

    settings_url = f"{base_url}api/admin/settings/cmf-chile"
    hostile_settings = {"clientId": "security-test-should-not-be-saved"}

    resp = owner_client.get(settings_url)
    runner.check_status("Settings: token user cannot read the server settings", resp, 403)

    resp = owner_client.put(settings_url, json=hostile_settings)
    runner.check_status("Settings: token user cannot save the server settings", resp, 403)

    if token_2:
        settings_user_b = second_user_client()
        resp = settings_user_b.get(settings_url)
        runner.check_status("Settings: second token user cannot read the server settings", resp, 403)
        settings_user_b.close()

    settings_pl_client = authenticate_private_link(base_url, plan_jwt, verify_ssl)
    resp = settings_pl_client.get(settings_url)
    runner.check_status("Settings: private link user cannot read the server settings", resp, 403)
    resp = settings_pl_client.put(settings_url, json=hostile_settings)
    runner.check_status("Settings: private link user cannot save the server settings", resp, 403)
    settings_pl_client.close()

    settings_plan_bearer = bearer_client(base_url, plan_jwt, verify_ssl)
    resp = settings_plan_bearer.get(settings_url)
    runner.check_status_in("Settings: plan JWT bearer cannot read the server settings", resp, {401, 403})
    resp = settings_plan_bearer.put(settings_url, json=hostile_settings)
    runner.check_status_in("Settings: plan JWT bearer cannot save the server settings", resp, {401, 403})
    settings_plan_bearer.close()
    settings_test_bearer = bearer_client(base_url, test_jwt, verify_ssl)
    resp = settings_test_bearer.get(settings_url)
    runner.check_status_in("Settings: test JWT bearer cannot read the server settings", resp, {401, 403})
    settings_test_bearer.close()

    # /settings.html is gated to ROLE_ADMIN on the OIDC chain, like /statistics.html: only the
    # anonymous redirect to login can be proved without a browser session.
    resp = unauthenticated_get(base_url, "settings.html", verify_ssl)
    runner.check("Settings: anonymous page request is sent to login",
                 resp.status_code == 302 and "login" in resp.headers.get("Location", ""),
                 f"HTTP {resp.status_code}, Location: {resp.headers.get('Location', 'none')}")

    # ===================================================================
    # 5. API TOKEN LIFECYCLE
    # ===================================================================
    print("\n--- 5. API token lifecycle ---")

    resp = owner_client.get(f"{base_url}api/token")
    runner.check_status("Token: user can list their tokens", resp, 200)
    own_token_ids = []
    if resp.status_code == 200:
        token_list = resp.json()
        runner.check("Token: list contains the auth token", len(token_list) > 0,
                     f"got {len(token_list)} tokens")
        own_token_ids = [t["_id"] for t in token_list]

    # regression: deleteToken returned wasAcknowledged(), so a matched-nothing
    # delete reported 200 while deleting nothing
    resp = owner_client.delete(f"{base_url}api/token/does-not-exist-xyz")
    runner.check_status("Token: deleting a nonexistent token returns 404", resp, 404)

    if token_2 and own_token_ids:
        user_b = second_user_client()

        resp = user_b.get(f"{base_url}api/token")
        b_token_ids = _row_ids(resp) if resp.status_code == 200 else None
        runner.check("Token: another user's listing excludes this user's tokens",
                     resp.status_code == 200 and not (set(own_token_ids) & set(b_token_ids or [])),
                     f"HTTP {resp.status_code}")

        resp = user_b.delete(f"{base_url}api/token/{own_token_ids[0]}")
        runner.check_status("Token: another user cannot delete this user's token", resp, 404)

        resp = owner_client.get(f"{base_url}api/currentuser")
        runner.check_status("Token: owner's token still valid after the attempt", resp, 200)

        user_b.close()

    # ===================================================================
    # 6. FAVORITE PLANS (owner access)
    # ===================================================================
    print("\n--- 6. Favorite plans (owner access) ---")

    fav_plan_name = "security-test-favorite-plan"

    resp = owner_client.get(f"{base_url}api/favorite-plans")
    runner.check_status("Favorites: owner can list favorites", resp, 200)

    resp = owner_client.post(f"{base_url}api/favorite-plans",
                             content=json.dumps({"plan": fav_plan_name}),
                             headers={"Content-Type": "application/json"})
    runner.check_status("Favorites: owner can add a favorite", resp, 200)
    if resp.status_code == 200:
        runner.check("Favorites: added plan appears in the list",
                     fav_plan_name in resp.json().get("plans", []),
                     f"got {resp.json()}")

    resp = owner_client.delete(f"{base_url}api/favorite-plans/{fav_plan_name}")
    runner.check_status("Favorites: owner can remove a favorite", resp, 200)
    if resp.status_code == 200:
        runner.check("Favorites: removed plan no longer in the list",
                     fav_plan_name not in resp.json().get("plans", []),
                     f"got {resp.json()}")

    # ===================================================================
    # RUN BUDGET (POST /api/runner answers 429 once a user's budget is used)
    # ===================================================================
    print("\n--- Run budget ---")
    budget_token = os.environ.get("CONFORMANCE_BUDGET_TOKEN")
    if budget_token:
        budget_user = bearer_client(base_url, budget_token, verify_ssl)
        budget_plan_id, budget_module = create_test_plan(budget_user, base_url, plan_name, config)
        runner_params = {"test": budget_module, "plan": budget_plan_id}

        resp = budget_user.post(f"{base_url}api/runner", params=runner_params)
        runner.check_status("Run budget: a run within the budget is created", resp, 201)

        resp = budget_user.post(f"{base_url}api/runner", params=runner_params)
        runner.check_status("Run budget: a run over the budget is refused with 429", resp, 429)
        if resp.status_code == 429:
            retry_after = resp.headers.get("retry-after", "")
            runner.check("Run budget: 429 carries Retry-After in seconds, within the hour",
                         retry_after.isdigit() and 1 <= int(retry_after) <= 3600, f"got {retry_after!r}")
            message = resp.json().get("error", "")
            runner.check("Run budget: 429 says how to self-host",
                         "docker images" in message and "image tag release-v" in message, f"got {message!r}")

        resp = budget_user.get(f"{base_url}api/runner/budget")
        windows = resp.json().get("windows", []) if resp.status_code == 200 else []
        runner.check("Run budget: GET /api/runner/budget reports the user's own limit and usage",
                     any(w.get("hours") == 1 and w.get("limit") == 1 and w.get("used") == 1 for w in windows),
                     f"HTTP {resp.status_code} {resp.text[:300]}")
        retry_after_seconds = resp.json().get("retryAfterSeconds") if resp.status_code == 200 else None
        runner.check("Run budget: GET /api/runner/budget says how long a user at a limit has to wait",
                     isinstance(retry_after_seconds, int) and 1 <= retry_after_seconds <= 3600,
                     f"HTTP {resp.status_code} {resp.text[:300]}")

        resp = owner_client.get(f"{base_url}api/runner/budget")
        windows = resp.json().get("windows", []) if resp.status_code == 200 else []
        runner.check("Run budget: GET /api/runner/budget does not report another user's usage or wait",
                     resp.status_code == 200 and not any(w.get("limit") == 1 for w in windows)
                     and resp.json().get("retryAfterSeconds") is None,
                     f"HTTP {resp.status_code} {resp.text[:300]}")

        resp = budget_user.get(f"{base_url}api/plan/{budget_plan_id}")
        runner.check("Run budget: the refused run was not added to the plan",
                     resp.status_code == 200
                     and sum(len(m.get("instances", [])) for m in resp.json().get("modules", [])) == 1,
                     f"HTTP {resp.status_code} {resp.text[:300]}")

        resp = owner_client.post(f"{base_url}api/runner", params={"test": budget_module, "plan": budget_plan_id})
        runner.check_status("Run budget: another user is still answered as before (404 for a plan that is not theirs)",
                            resp, 404)
        budget_user.close()
    else:
        print("  NOTE: CONFORMANCE_BUDGET_TOKEN not set; skipping run budget checks")

    owner_client.close()

    return runner.summary()


def main():
    try:
        exit_code = run_tests()
    except Exception:
        traceback.print_exc()
        print("\nSecurity tests failed with an exception")
        exit_code = 1
    sys.exit(exit_code)


if __name__ == "__main__":
    main()
