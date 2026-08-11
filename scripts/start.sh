#!/usr/bin/env bash
# start.sh - Launch the ife-java-1gb-simulator jar as a detached background process
#             and poll its /health endpoint until it reports UP.
#
# Usage:
#   ./scripts/start.sh [--env-name <name>] [--port <port>]
#
# Defaults: --env-name local, --port 8080
#
# Must be run from the project root (CWD = project root).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${PROJECT_ROOT}"

ENV_NAME="local"
PORT="8080"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env-name)
      ENV_NAME="$2"
      shift 2
      ;;
    --port)
      PORT="$2"
      shift 2
      ;;
    *)
      echo "ERROR: unknown argument '$1'" >&2
      echo "Usage: $0 [--env-name <name>] [--port <port>]" >&2
      exit 1
      ;;
  esac
done

JAR_PATH="target/ife-java-1gb-simulator-1.0.0.jar"
if [[ ! -f "${JAR_PATH}" ]]; then
  echo "ERROR: ${JAR_PATH} not found. Run ./scripts/build.sh first." >&2
  exit 1
fi

mkdir -p generated-runs

export ENABLE_IFE_SIMULATION=true
export IFE_ENVIRONMENT_NAME="${ENV_NAME}"
export SERVER_PORT="${PORT}"

echo "==> Starting ife-java-1gb-simulator (env-name=${ENV_NAME}, port=${PORT})..."

nohup java -jar "${JAR_PATH}" >> generated-runs/app.log 2>&1 &
PID=$!
disown "${PID}" 2>/dev/null || true

echo "${PID}" > ./ife-simulator.pid
echo "==> Launched PID ${PID}. Logs: generated-runs/app.log"

HEALTH_URL="http://127.0.0.1:${PORT}/health"
MAX_WAIT_SECONDS=60
POLL_INTERVAL_SECONDS=2
elapsed=0

echo "==> Polling ${HEALTH_URL} for readiness (timeout ${MAX_WAIT_SECONDS}s)..."

while [[ "${elapsed}" -lt "${MAX_WAIT_SECONDS}" ]]; do
  if command -v curl >/dev/null 2>&1; then
    response="$(curl -s -o /dev/null -w '%{http_code}' "${HEALTH_URL}" || true)"
    if [[ "${response}" == "200" ]]; then
      body="$(curl -s "${HEALTH_URL}" || true)"
      if [[ "${body}" == *'"status":"UP"'* ]]; then
        echo "Simulator is UP (PID ${PID})"
        exit 0
      fi
    fi
  else
    echo "ERROR: curl is required to poll the health endpoint but was not found." >&2
    exit 1
  fi
  sleep "${POLL_INTERVAL_SECONDS}"
  elapsed=$((elapsed + POLL_INTERVAL_SECONDS))
done

echo "ERROR: Simulator did not report UP within ${MAX_WAIT_SECONDS}s." >&2
echo "The process (PID ${PID}) has been left running. Check generated-runs/app.log for details." >&2
exit 1
