param(
    [string]$Endpoint = "",
    [string]$Repository = "",
    [string]$Username = "admin",
    [string]$Password = $env:BUGMEMORY_ADMIN_PASSWORD
)

if (-not [string]::IsNullOrWhiteSpace($Endpoint)) {
    if ([string]::IsNullOrWhiteSpace($Password)) {
        Write-Error "Set BUGMEMORY_ADMIN_PASSWORD or pass -Password when evaluating a running instance."
        exit 1
    }
    $pair = "$($Username):$($Password)"
    $encoded = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes($pair))
    $uri = "$($Endpoint.TrimEnd('/'))/api/evaluate"
    if (-not [string]::IsNullOrWhiteSpace($Repository)) {
        $uri = "$($uri)?repository=$([uri]::EscapeDataString($Repository))"
    }
    $result = Invoke-RestMethod -Method Post -Uri $uri -Headers @{ Authorization = "Basic $encoded" }
    Write-Output $result.summaryTable
    exit 0
}

if (Test-Path "C:\Program Files\Java\jdk-21\bin\java.exe") {
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-21"
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
}

mvn test "-Dtest=RetrievalEvaluationBenchmarkTest"
exit $LASTEXITCODE
