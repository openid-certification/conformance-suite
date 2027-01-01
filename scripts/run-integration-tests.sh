#!/bin/bash
#
# Run integration tests locally.
#
# Usage:
#   ./scripts/run-integration-tests.sh [run-tests.sh option] [--rerun ID] [--stdout]
#
# Examples:
#   ./scripts/run-integration-tests.sh --federation-tests
#   ./scripts/run-integration-tests.sh --federation-tests --stdout
#   ./scripts/run-integration-tests.sh --vc-tests
#   ./scripts/run-integration-tests.sh --ekyc-tests --rerun 3
#   ./scripts/run-integration-tests.sh --ekyc-tests --rerun 3:2
#   ./scripts/run-integration-tests.sh --ekyc-tests --rerun 1,3
#
# Available options (passed through to run-tests.sh):
#   --client-tests --oidcc-tests --fapi-tests --ciba-tests
#   --local-provider-tests --panva-tests --ekyc-tests --authzen-tests
#   --federation-tests --ssf-tests --vc-tests
#
# Rerun options (requires same suite option as original run):
#   --rerun N       Rerun plan number N
#   --rerun N:M     Rerun module M of plan N
#   --rerun N,M     Rerun plans N and M
#
# Additional options:
#   --stdout        Print output directly to terminal instead of a temporary file
#
# Prerequisites:
#   - MongoDB running on 127.0.0.1:27017 (via devenv or docker-compose)
#   - Nginx HTTPS proxy running (ports 8443/8444 -> 8080)
#   - ../conformance-suite-private checkout (for test configs)
#   - --authzen-tests: authzen-auth-proxy running and '127.0.0.1 authzen-auth-proxy' in
#     /etc/hosts (see the authzen-auth-proxy service in docker-compose-localtest.yml)
#   - Python 3 with pyparsing >= 3

set -euo pipefail

SUITE_DIR="$(cd "$(dirname "$0")/.." && pwd)"

# For worktrees, devenv state lives in the main repo. Resolve it.
MAIN_REPO="$(dirname "$(git -C "$SUITE_DIR" rev-parse --git-common-dir 2>/dev/null)" 2>/dev/null)"

# Add devenv profile to PATH for tools like mongosh (added first so venv python takes priority)
for candidate in "${SUITE_DIR}/.devenv/profile/bin" "${MAIN_REPO}/.devenv/profile/bin"; do
    if [ -d "$candidate" ]; then
        export PATH="${candidate}:$PATH"
        break
    fi
done

# Activate the devenv venv so python3 has all required dependencies (httpx, pyparsing, cryptography)
# Added after profile so venv python (with httpx etc) takes priority over profile python
for candidate in "${SUITE_DIR}/.devenv/state/venv" "${MAIN_REPO}/.devenv/state/venv"; do
    if [ -d "$candidate" ]; then
        export PATH="${candidate}/bin:$PATH"
        break
    fi
done

MAIN_CLASS=net.openid.conformance.Application
CLASSES_DIR="${SUITE_DIR}/target/classes"
DEP_CP_FILE="${SUITE_DIR}/target/dev-classpath.txt"
SERVER_PORT=8080
SERVER_LOG="${SUITE_DIR}/target/server.log"

# Parse arguments
PRINT_TO_TERMINAL=false
TEST_LOG=""
ARGS=()
for arg in "$@"; do
    if [ "$arg" == "--stdout" ]; then
        PRINT_TO_TERMINAL=true
    else
        ARGS+=("$arg")
    fi
done
set -- "${ARGS[@]}"

# Auto-capture all output to a log file unless --stdout is specified
if [ "$PRINT_TO_TERMINAL" = false ]; then
    TEST_LOG="/tmp/integration-test-$(date +%Y%m%d-%H%M%S).log"
    echo "==> Logging to: $TEST_LOG"
    # Save original stdout so we can print the final result summary there
    exec 3>&1
    exec > "$TEST_LOG" 2>&1
fi

# Default test suite if none specified
if [ "$#" -eq 0 ]; then
    set -- --federation-tests
fi
TEST_SUITE="$1"

die() { echo "ERROR: $*" >&2; exit 1; }

# --- 1. Build ---
# Use `mvn compile` + classpath launch instead of `mvn clean package` + fat-JAR;
# this skips spring-boot-maven-plugin:repackage (~20 s) and avoids `clean` (~70 s
# of redundant work). Only used locally — CI builds the fat JAR via its own step.
echo "==> Compiling..."
cd "$SUITE_DIR"
mvn -B -DskipTests -Dpmd.skip compile || die "Build failed"
[ -f "$CLASSES_DIR/net/openid/conformance/Application.class" ] || die "Compiled classes not found at $CLASSES_DIR"
# Cache the dependency classpath; regenerate if missing or older than pom.xml.
# `-DincludeScope=runtime` excludes provided-scope deps — notably spring-boot-devtools,
# which auto-activates from target/classes and breaks the test runner (modules
# go to INTERRUPTED) due to its RestartClassLoader.
if [ ! -s "$DEP_CP_FILE" ] || [ "$SUITE_DIR/pom.xml" -nt "$DEP_CP_FILE" ]; then
    echo "==> Resolving dependency classpath..."
    mvn -B -q dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile="$DEP_CP_FILE" || die "Classpath resolve failed"
fi
APP_CP="$CLASSES_DIR:$(cat "$DEP_CP_FILE")"

# --- 2. Kill existing server ---
echo "==> Stopping any existing server..."
pkill -f "$MAIN_CLASS" || true
# Kill anything on the server port
kill $(lsof -tiTCP:${SERVER_PORT} -sTCP:LISTEN 2>/dev/null) 2>/dev/null || true
sleep 1

# --- 3. Detect ngrok tunnel ---
NGROK_HOSTNAME=""
NGROK_URL=$(curl -s http://localhost:4040/api/tunnels 2>/dev/null | python3 -c 'import sys,json; t=json.load(sys.stdin).get("tunnels",[]); print(t[0]["public_url"] if t else "")' 2>/dev/null || true)
if [ -n "$NGROK_URL" ]; then
    echo "==> Detected ngrok tunnel: $NGROK_URL"
    export EXTERNAL_URL="$NGROK_URL"
    NGROK_HOSTNAME=$(python3 -c "import urllib.parse; print(urllib.parse.urlsplit('$NGROK_URL').hostname)")
    echo "==> Ngrok hostname: $NGROK_HOSTNAME"
    # Generate VP test signing key+cert with ngrok hostname in SAN so x509_san_dns tests work
    if [ "$TEST_SUITE" = "--vc-tests" ]; then
        echo "==> Generating VP test cert with ngrok hostname in SAN..."
        # Regenerate the leaf signing keys under the committed CA so runtime chains
        # match the CA registered with external trust lists (e.g. the Geneva RICAL).
        # vp-server-jwk.json is NOT regenerated: it signs the VCI wallet tests' status
        # list tokens and is minted under certs-keys/vci-test-root.crt.
        # To re-mint it, run this script's generator by hand with --ca-key-input
        # certs-keys/vci-test-root-key.json --ca-cert-input certs-keys/vci-test-root.crt
        # --server-output certs-keys/vp-server-jwk.json, and commit the result.
        python3 "${SUITE_DIR}/scripts/generate-vp-test-cert.py" \
            --hostname "$NGROK_HOSTNAME" \
            --output "${SUITE_DIR}/scripts/certs-keys/vp-signing-jwk.json" \
            --second-output "${SUITE_DIR}/scripts/certs-keys/vp-signing-jwk-2.json" \
            --mdoc-output "${SUITE_DIR}/scripts/certs-keys/vp-mdoc-signing-jwk.json" \
            --ca-key-input "${SUITE_DIR}/scripts/certs-keys/vp-signing-ca-jwk.json" \
            --ca-cert-input "${SUITE_DIR}/scripts/certs-keys/vp-signing-ca.crt"
    fi
fi

# --- 4. Start server in background ---
echo "==> Starting server (logging to ${SERVER_LOG})..."
if [ "$TEST_SUITE" = "--security-tests" ]; then
    # Security tests run in non-dev mode with API token auth
    SECURITY_TOKEN=$(python3 -c "import secrets; print(secrets.token_urlsafe(48))")
    SECURITY_TOKEN_2=$(python3 -c "import secrets; print(secrets.token_urlsafe(48))")
    SECURITY_EXPIRED_TOKEN=$(python3 -c "import secrets; print(secrets.token_urlsafe(48))")
    # a user allowed one test module an hour, for the run budget checks
    SECURITY_BUDGET_TOKEN=$(python3 -c "import secrets; print(secrets.token_urlsafe(48))")
    mongosh mongodb://127.0.0.1:27017/test_suite --quiet --eval "
      db.API_TOKEN.updateOne(
        { _id: 'security_test_token' },
        { \$set: { _id: 'security_test_token', owner: { sub: 'security-test', iss: 'https://localhost.emobix.co.uk:8443' }, info: {}, token: '${SECURITY_TOKEN}', expires: null } },
        { upsert: true }
      );
      db.API_TOKEN.updateOne(
        { _id: 'security_test_token_2' },
        { \$set: { _id: 'security_test_token_2', owner: { sub: 'security-test-2', iss: 'https://localhost.emobix.co.uk:8443' }, info: {}, token: '${SECURITY_TOKEN_2}', expires: null } },
        { upsert: true }
      );
      db.API_TOKEN.updateOne(
        { _id: 'security_test_expired_token' },
        { \$set: { _id: 'security_test_expired_token', owner: { sub: 'security-test', iss: 'https://localhost.emobix.co.uk:8443' }, info: {}, token: '${SECURITY_EXPIRED_TOKEN}', expires: NumberLong(1) } },
        { upsert: true }
      );
      db.API_TOKEN.updateOne(
        { _id: 'security_test_budget_token' },
        { \$set: { _id: 'security_test_budget_token', owner: { sub: 'security-test-budget', iss: 'https://localhost.emobix.co.uk:8443' }, info: {}, token: '${SECURITY_BUDGET_TOKEN}', expires: null } },
        { upsert: true }
      );
      db.RUN_BUDGET_OVERRIDE.updateOne(
        { _id: 'security_test_budget' },
        { \$set: { owner: { sub: 'security-test-budget', iss: 'https://localhost.emobix.co.uk:8443' }, perHour: 1, expires: '2999-01-01T00:00:00Z' } },
        { upsert: true }
      );
      db.TEST_INFO.deleteMany({ 'owner.sub': 'security-test-budget', 'owner.iss': 'https://localhost.emobix.co.uk:8443' })" || die "Failed to insert API tokens into MongoDB"
    export CONFORMANCE_TOKEN="$SECURITY_TOKEN"
    export CONFORMANCE_TOKEN_2="$SECURITY_TOKEN_2"
    export CONFORMANCE_EXPIRED_TOKEN="$SECURITY_EXPIRED_TOKEN"
    export CONFORMANCE_BUDGET_TOKEN="$SECURITY_BUDGET_TOKEN"
    export CONFORMANCE_SERVER_HTTP="http://localhost.emobix.co.uk:${SERVER_PORT}/"
    echo "    API tokens inserted into MongoDB"
    java -cp "$APP_CP" "$MAIN_CLASS" \
      --fintechlabs.devmode=false \
      --fintechlabs.run_budget.per_hour=1000000 \
      --spring.mongodb.uri=mongodb://127.0.0.1:27017/test_suite \
      --fintechlabs.base_url=https://localhost.emobix.co.uk:8443 \
      --fintechlabs.base_mtls_url=https://localhost.emobix.co.uk:8444 \
      --fintechlabs.base_http_url=http://localhost.emobix.co.uk:8080 \
      --server.port="$SERVER_PORT" \
      > "$SERVER_LOG" 2>&1 &
else
    java -cp "$APP_CP" "$MAIN_CLASS" \
      --spring.profiles.active=dev \
      --server.port="$SERVER_PORT" \
      > "$SERVER_LOG" 2>&1 &
fi
SERVER_PID=$!
echo "    Server PID: $SERVER_PID"

# Ensure we clean up the server on exit
cleanup() {
    echo ""
    echo "==> Stopping server (PID $SERVER_PID)..."
    kill "$SERVER_PID" 2>/dev/null || true
    wait "$SERVER_PID" 2>/dev/null || true
    # Restore VP signing JWK and CA cert overwritten by generate-vp-test-cert.py
    git -C "$SUITE_DIR" checkout -- scripts/certs-keys/vp-signing-jwk.json scripts/certs-keys/vp-signing-jwk-2.json scripts/certs-keys/vp-mdoc-signing-jwk.json scripts/certs-keys/vp-signing-ca.crt 2>/dev/null || true
    echo "==> Done."
}
trap cleanup EXIT INT TERM

# --- 5. Run tests ---
echo "==> Running tests: $TEST_SUITE"
"${SUITE_DIR}/.gitlab-ci/run-tests.sh" "$@" && TEST_EXIT=0 || TEST_EXIT=$?

echo ""
if [ "$TEST_EXIT" -eq 0 ]; then
    echo "==> Tests passed!"
else
    echo "==> Tests failed (exit code $TEST_EXIT)"
fi

# Print result to original stdout if output was redirected to a log file
if [ -n "$TEST_LOG" ]; then
    if [ "$TEST_EXIT" -eq 0 ]; then
        echo "==> Tests passed!" >&3
    else
        echo "==> Tests failed (exit code $TEST_EXIT)" >&3
    fi
fi

exit "$TEST_EXIT"
