#!/usr/bin/env bash
# build.sh - Build the ife-java-1gb-simulator Spring Boot jar via the Maven Wrapper.
#
# Usage:
#   ./scripts/build.sh
#
# Must be run from the project root (CWD = project root).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

cd "${PROJECT_ROOT}"

if [[ ! -x "./mvnw" ]]; then
  echo "ERROR: ./mvnw (Maven Wrapper) not found or not executable in ${PROJECT_ROOT}" >&2
  exit 1
fi

echo "==> Building ife-java-1gb-simulator (mvnw -q -DskipTests package)..."

if ./mvnw -q -DskipTests package; then
  echo "==> BUILD SUCCESS: jar produced under target/"
  exit 0
else
  status=$?
  echo "==> BUILD FAILED (exit code ${status})" >&2
  exit "${status}"
fi
