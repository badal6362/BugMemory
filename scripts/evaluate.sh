#!/usr/bin/env bash
set -euo pipefail

if [[ -n "${BUGMEMORY_URL:-}" ]]; then
  USER_NAME="${BUGMEMORY_ADMIN_USER:-admin}"
  PASS="${BUGMEMORY_ADMIN_PASSWORD:?BUGMEMORY_ADMIN_PASSWORD is required}"
  QUERY=""
  if [[ -n "${1:-}" ]]; then
    QUERY="?repository=$1"
  fi
  curl -fsS -u "${USER_NAME}:${PASS}" -X POST "${BUGMEMORY_URL%/}/api/evaluate${QUERY}" | jq -r '.summaryTable'
  exit 0
fi

mvn test -Dtest=RetrievalEvaluationBenchmarkTest
