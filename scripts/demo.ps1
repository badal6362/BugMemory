param(
    [switch]$LiveBackend
)

Write-Host "=== BugMemory Interactive Demo Script ===" -ForegroundColor Cyan
Write-Host "1. Verifying retrieval accuracy & 200-query load benchmark..."
if (Test-Path "C:\Program Files\Java\jdk-21\bin\java.exe") {
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-21"
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
}
mvn -q test "-Dtest=RetrievalEvaluationBenchmarkTest,SearchLoadBenchmarkTest"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host ""
Write-Host "2. Building static React UI bundle..."
Set-Location "$PSScriptRoot\..\frontend"
npm run build:spring
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host ""
Write-Host "3. Demo Scenarios to Try:" -ForegroundColor Green
Write-Host "   - Verified NPE + Redaction : Click 'Load sample trace' -> Ctrl+Enter"
Write-Host "   - Stale Fix Warning        : Open Match #2 (#88)"
Write-Host "   - Verifier Fallback        : Visit /bug/91 -> 'Explanation unavailable, showing evidence only'"
Write-Host "   - No Match Threshold       : Search 'com.acme.UnknownException: no-match'"
Write-Host "   - XSS + Secret Safety      : Search 'xss-fixture'"
Write-Host "   - Command Palette          : Press Ctrl+K"

if ($LiveBackend) {
    Set-Location "$PSScriptRoot\.."
    Write-Host ""
    Write-Host "Launching Spring Boot + PostgreSQL (ensure 'docker compose up -d postgres' is running)..."
    mvn spring-boot:run
} else {
    Write-Host ""
    Write-Host "Launching frontend preview with realistic mock API at http://127.0.0.1:5173/ ..."
    npx vite preview --host 127.0.0.1 --port 5173
}
