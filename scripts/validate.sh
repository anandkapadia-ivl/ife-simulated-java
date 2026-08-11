#!/usr/bin/env bash
# validate.sh - Re-validate every artifact manifest entry for a run (existence,
#               header/signature, checksum) via the simulator's validate API.
#
# Usage:
#   ./scripts/validate.sh --run-id <runId> [--base-url http://127.0.0.1:8080]
#
# Must be run from the project root (CWD = project root).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${PROJECT_ROOT}"

BASE_URL="http://127.0.0.1:8080"
RUN_ID=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --run-id)
      RUN_ID="$2"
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
  echo "Usage: $0 --run-id <runId> [--base-url <url>]" >&2
  exit 1
fi

if ! command -v curl >/dev/null 2>&1; then
  echo "ERROR: curl is required." >&2
  exit 1
fi

VALIDATE_URL="${BASE_URL}/api/v1/runs/${RUN_ID}/validate"
echo "==> POST ${VALIDATE_URL}"

TMP_BODY="$(mktemp)"
STATUS_CODE="$(curl -s -w '%{http_code}' -o "${TMP_BODY}" -X POST "${VALIDATE_URL}" \
  -H 'Content-Type: application/json' \
  -d '{}')"
BODY="$(cat "${TMP_BODY}")"
rm -f "${TMP_BODY}"

if [[ "${STATUS_CODE}" != 2* ]]; then
  echo "ERROR: validation request failed with HTTP ${STATUS_CODE}" >&2
  echo "${BODY}" >&2
  exit 1
fi

PYTHON_BIN="python3"
if ! command -v python3 >/dev/null 2>&1; then
  PYTHON_BIN="python"
fi

OVERALL_STATUS="$("${PYTHON_BIN}" -c "import sys, json; print(json.loads(sys.argv[1]).get('overallStatus', ''))" "${BODY}" 2>/dev/null || true)"
REPORT_PATH="$("${PYTHON_BIN}" -c "import sys, json; print(json.loads(sys.argv[1]).get('validationReportPath', ''))" "${BODY}" 2>/dev/null || true)"

echo "runId:                 ${RUN_ID}"
echo "overallStatus:         ${OVERALL_STATUS}"
echo "validationReportPath:  ${REPORT_PATH}"
