#!/usr/bin/env bash
# cleanup.sh - Remove temp scratch files for a run, or purge the entire run
#              directory. Never touches anything outside generated-runs/<runId>/.
#
# Usage:
#   ./scripts/cleanup.sh --run-id <runId> [--purge]
#
# Without --purge: recursively deletes any *.tmp file under generated-runs/<runId>/.
# With --purge:     deletes generated-runs/<runId>/ entirely (after printing a warning).
#
# Must be run from the project root (CWD = project root).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${PROJECT_ROOT}"

RUN_ID=""
PURGE=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --run-id)
      RUN_ID="$2"
      shift 2
      ;;
    --purge)
      PURGE=true
      shift 1
      ;;
    *)
      echo "ERROR: unknown argument '$1'" >&2
      exit 1
      ;;
  esac
done

if [[ -z "${RUN_ID}" ]]; then
  echo "ERROR: --run-id is required." >&2
  echo "Usage: $0 --run-id <runId> [--purge]" >&2
  exit 1
fi

# Guard against path traversal / accidental escapes outside generated-runs/<runId>/.
if [[ "${RUN_ID}" == *".."* || "${RUN_ID}" == *"/"* || "${RUN_ID}" == *"\\"* ]]; then
  echo "ERROR: --run-id contains invalid path characters: '${RUN_ID}'" >&2
  exit 1
fi

RUN_DIR="generated-runs/${RUN_ID}"
RUN_DIR_ABS="${PROJECT_ROOT}/${RUN_DIR}"

if [[ ! -d "${RUN_DIR_ABS}" ]]; then
  echo "ERROR: run directory not found: ${RUN_DIR}" >&2
  exit 1
fi

if [[ "${PURGE}" == true ]]; then
  echo "=================================================================="
  echo "WARNING: about to PERMANENTLY and RECURSIVELY delete:"
  echo "  ${RUN_DIR_ABS}"
  echo "=================================================================="
  rm -rf "${RUN_DIR_ABS}"
  echo "==> Purged run directory: ${RUN_DIR}"
else
  echo "==> Cleaning temp scratch (*.tmp) files under ${RUN_DIR}"
  found_any=false
  while IFS= read -r -d '' f; do
    found_any=true
    echo "Removing: ${f}"
    rm -f "${f}"
  done < <(find "${RUN_DIR_ABS}" -type f -name '*.tmp' -print0)

  if [[ "${found_any}" == false ]]; then
    echo "==> No *.tmp files found under ${RUN_DIR}."
  fi
  echo "==> cleanup.sh completed (temp-only mode)."
fi
