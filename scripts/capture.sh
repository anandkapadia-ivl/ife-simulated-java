#!/usr/bin/env bash
# capture.sh - Trigger native diagnostic capture for a run, then generate the
#              exact-size synthetic artifact variants and merge them into the
#              run's manifest.
#
# Usage:
#   ./scripts/capture.sh --run-id <runId> [--scenario <scenarioId>] \
#       [--artifacts logs,memory,execution_state] \
#       [--sizes logs=500MB,memory=500MB,execution_state=500MB] \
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
ARTIFACTS="logs,memory,execution_state"
SIZES="logs=500MB,memory=500MB,execution_state=500MB"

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
    --artifacts)
      ARTIFACTS="$2"
      shift 2
      ;;
    --sizes)
      SIZES="$2"
      shift 2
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

# --- Step 1: native capture ---
ARTIFACTS_JSON="$("${PYTHON_BIN}" -c "
import json, sys
items = [a.strip() for a in sys.argv[1].split(',') if a.strip()]
print(json.dumps(items))
" "${ARTIFACTS}")"

CAPTURE_BODY="$("${PYTHON_BIN}" -c "
import json, sys
run_id = sys.argv[1]
artifacts = json.loads(sys.argv[2])
print(json.dumps({'runId': run_id, 'artifacts': artifacts, 'mode': 'native'}))
" "${RUN_ID}" "${ARTIFACTS_JSON}")"

CAPTURE_URL="${BASE_URL}/api/v1/scenarios/${SCENARIO}/capture"
echo "==> Step 1/2: POST ${CAPTURE_URL}"
echo "    body: ${CAPTURE_BODY}"

TMP_BODY="$(mktemp)"
STATUS_CODE="$(curl -s -w '%{http_code}' -o "${TMP_BODY}" -X POST "${CAPTURE_URL}" \
  -H 'Content-Type: application/json' \
  -d "${CAPTURE_BODY}")"
CAPTURE_RESPONSE="$(cat "${TMP_BODY}")"
rm -f "${TMP_BODY}"

if [[ "${STATUS_CODE}" != 2* ]]; then
  echo "ERROR: native capture failed with HTTP ${STATUS_CODE}" >&2
  echo "${CAPTURE_RESPONSE}" >&2
  exit 1
fi

echo "==> Native capture response:"
echo "${CAPTURE_RESPONSE}"

# --- Step 2: synthetic artifact generation ---
RUN_DIR="generated-runs/${RUN_ID}"
echo "==> Step 2/2: generating synthetic size-stress artifacts into ${RUN_DIR}"

set +e
"${PYTHON_BIN}" "${SCRIPT_DIR}/generate_synthetic_artifacts.py" \
  --run-dir "${RUN_DIR}" \
  --run-id "${RUN_ID}" \
  --scenario-id "${SCENARIO}" \
  --sizes "${SIZES}" \
  --seed 20260808
GEN_EXIT=$?
set -e

echo ""
echo "==================== capture.sh summary ===================="
echo "runId:              ${RUN_ID}"
echo "scenarioId:         ${SCENARIO}"
echo "native capture:     HTTP ${STATUS_CODE} (OK)"
echo "synthetic generator exit code: ${GEN_EXIT}"
echo "==============================================================="

if [[ "${GEN_EXIT}" -ne 0 ]]; then
  echo "ERROR: synthetic artifact generation reported failures (exit ${GEN_EXIT})." >&2
  exit "${GEN_EXIT}"
fi

echo "==> capture.sh completed successfully."
