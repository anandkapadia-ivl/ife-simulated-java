#!/usr/bin/env bash
# stop.sh - Stop a scenario run via the REST API and, optionally, terminate the
#           background simulator process started by start.sh.
#
# Usage:
#   ./scripts/stop.sh --run-id <runId> [--scenario <scenarioId>] [--kill-process] \
#       [--base-url http://127.0.0.1:8080]
#
# Must be run from the project root (CWD = project root).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${PROJECT_ROOT}"

BASE_URL="http://127.0.0.1:8080"
RUN_ID=""
SCENARIO=""
KILL_PROCESS=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --run-id)
      RUN_ID="$2"
      shift 2
      ;;
    --scenario)
      SCENARIO="$2"
      shift 2
      ;;
    --kill-process)
      KILL_PROCESS=true
      shift 1
      ;;
    --base-url)
      BASE_URL="$2"
      shift 2
      ;;
    *)
      echo "ERROR: unknown argument '$1'" >&2
      exit 1
      ;;
  esac
done

if [[ -z "${RUN_ID}" ]]; then
  echo "ERROR: --run-id is required." >&2
  echo "Usage: $0 --run-id <runId> [--scenario <scenarioId>] [--kill-process] [--base-url <url>]" >&2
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

if [[ -z "${SCENARIO}" ]]; then
  echo "==> --scenario not given; looking it up via GET /api/v1/runs/${RUN_ID}/status"
  STATUS_BODY="$(curl -s "${BASE_URL}/api/v1/runs/${RUN_ID}/status")"
  SCENARIO="$("${PYTHON_BIN}" -c "import sys, json; print(json.loads(sys.argv[1]).get('scenarioId', ''))" "${STATUS_BODY}" 2>/dev/null || true)"
  if [[ -z "${SCENARIO}" ]]; then
    echo "ERROR: could not resolve scenarioId from status endpoint. Response was:" >&2
    echo "${STATUS_BODY}" >&2
    exit 1
  fi
  echo "==> Resolved scenarioId: ${SCENARIO}"
fi

STOP_URL="${BASE_URL}/api/v1/scenarios/${SCENARIO}/stop"
STOP_BODY="$("${PYTHON_BIN}" -c "import json, sys; print(json.dumps({'runId': sys.argv[1]}))" "${RUN_ID}")"

echo "==> POST ${STOP_URL}"
echo "    body: ${STOP_BODY}"

TMP_BODY="$(mktemp)"
STATUS_CODE="$(curl -s -w '%{http_code}' -o "${TMP_BODY}" -X POST "${STOP_URL}" \
  -H 'Content-Type: application/json' \
  -d "${STOP_BODY}")"
RESPONSE="$(cat "${TMP_BODY}")"
rm -f "${TMP_BODY}"

if [[ "${STATUS_CODE}" != 2* ]]; then
  echo "ERROR: scenario stop failed with HTTP ${STATUS_CODE}" >&2
  echo "${RESPONSE}" >&2
  exit 1
fi

echo "==> Scenario stopped:"
echo "${RESPONSE}"

if [[ "${KILL_PROCESS}" == true ]]; then
  PID_FILE="./ife-simulator.pid"
  if [[ -f "${PID_FILE}" ]]; then
    PID="$(cat "${PID_FILE}")"
    echo "==> --kill-process given; terminating PID ${PID}"
    if kill "${PID}" 2>/dev/null; then
      echo "==> Sent termination signal to PID ${PID}"
    else
      echo "WARNING: could not terminate PID ${PID} (already stopped?)" >&2
    fi
    rm -f "${PID_FILE}"
  else
    echo "WARNING: --kill-process given but ${PID_FILE} was not found; nothing to terminate." >&2
  fi
fi

echo "==> stop.sh completed."
