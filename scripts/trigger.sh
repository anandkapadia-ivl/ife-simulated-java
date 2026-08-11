#!/usr/bin/env bash
# trigger.sh - Start a scenario run against the ife-java-1gb-simulator REST API.
#
# Usage:
#   ./scripts/trigger.sh --scenario <scenarioId> [--base-url <url>]
#
# Valid scenario IDs:
#   JAVA-MEM-REFERENCE-LEAK-001
#   JAVA-CONC-THREAD-DEADLOCK-001
#   JAVA-POOL-CONNECTION-EXHAUSTION-001
#
# Must be run from the project root (CWD = project root).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${PROJECT_ROOT}"

BASE_URL="http://127.0.0.1:8080"
SCENARIO=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --scenario)
      SCENARIO="$2"
      shift 2
      ;;
    --base-url)
      BASE_URL="$2"
      shift 2
      ;;
    *)
      echo "ERROR: unknown argument '$1'" >&2
      echo "Usage: $0 --scenario <scenarioId> [--base-url <url>]" >&2
      exit 1
      ;;
  esac
done

if [[ -z "${SCENARIO}" ]]; then
  echo "ERROR: --scenario is required." >&2
  echo "Usage: $0 --scenario <scenarioId> [--base-url <url>]" >&2
  exit 1
fi

if ! command -v curl >/dev/null 2>&1; then
  echo "ERROR: curl is required." >&2
  exit 1
fi

PYTHON_BIN="python3"
if ! command -v python3 >/dev/null 2>&1; then
  PYTHON_BIN="python"
fi

URL="${BASE_URL}/api/v1/scenarios/${SCENARIO}/start"

echo "==> POST ${URL}"

HTTP_STATUS=$(mktemp)
RESPONSE_BODY=$(curl -s -w '%{http_code}' -o "${HTTP_STATUS}.body" -X POST "${URL}" \
  -H 'Content-Type: application/json' \
  -d '{}')
STATUS_CODE="${RESPONSE_BODY}"
BODY="$(cat "${HTTP_STATUS}.body")"
rm -f "${HTTP_STATUS}" "${HTTP_STATUS}.body"

if [[ "${STATUS_CODE}" != 2* ]]; then
  echo "ERROR: scenario start failed with HTTP ${STATUS_CODE}" >&2
  echo "${BODY}" >&2
  exit 1
fi

RUN_ID="$("${PYTHON_BIN}" -c "import sys, json; print(json.loads(sys.argv[1]).get('runId', ''))" "${BODY}" 2>/dev/null || true)"
CORRELATION_ID="$("${PYTHON_BIN}" -c "import sys, json; print(json.loads(sys.argv[1]).get('correlationId', ''))" "${BODY}" 2>/dev/null || true)"

if [[ -z "${RUN_ID}" ]]; then
  echo "ERROR: could not parse 'runId' from response body:" >&2
  echo "${BODY}" >&2
  exit 1
fi

printf '%s' "${RUN_ID}" > ./.last-run-id

echo "runId: ${RUN_ID}"
echo "correlationId: ${CORRELATION_ID}"
echo "==> Wrote runId to ./.last-run-id"
