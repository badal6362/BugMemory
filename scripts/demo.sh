#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

echo "=== BugMemory Interactive Demo ==="
echo "1. Running retrieval evaluation & 200-query load benchmark..."
(cd "$ROOT_DIR" && mvn -q test -Dtest=RetrievalEvaluationBenchmarkTest,SearchLoadBenchmarkTest)

echo "2. Building React SPA bundle for Spring Boot..."
(cd "$ROOT_DIR/frontend" && npm run build:spring)

echo "3. Demo payloads to test in UI:"
echo "   - Verified match + redaction : Click 'Load sample trace' -> Ctrl/Cmd+Enter"
echo "   - Verifier fallback          : Open /bug/91"
echo "   - Weak threshold             : Paste trace containing 'no-match'"
echo "   - XSS + Secret guard         : Paste trace containing 'xss-fixture'"
echo "   - Command Palette            : Press Ctrl/Cmd+K"

if [[ "${1:-}" == "--live" ]]; then
  cd "$ROOT_DIR"
  mvn spring-boot:run
else
  cd "$ROOT_DIR/frontend"
  npx vite preview --host 127.0.0.1 --port 5173
fi
