param(
    [int]$Count = 3
)

$jarPath = Join-Path $PSScriptRoot "..\worker\target\worker-0.1.0-SNAPSHOT.jar"
if (-not (Test-Path $jarPath)) {
    Write-Error "Worker JAR not found at $jarPath. Run '.\mvnw.cmd package -DskipTests' first."
    exit 1
}

$logDir = Join-Path $PSScriptRoot "..\target\worker-logs"
New-Item -ItemType Directory -Path $logDir -Force | Out-Null
$pidFile = Join-Path $logDir "worker-pids.txt"
if (Test-Path $pidFile) {
    Remove-Item $pidFile -Force
}

for ($i = 1; $i -le $Count; $i++) {
    $outLog = Join-Path $logDir "worker-$i.out.log"
    $errLog = Join-Path $logDir "worker-$i.err.log"
    $proc = Start-Process -FilePath "java" `
        -ArgumentList "-jar", $jarPath `
        -RedirectStandardOutput $outLog `
        -RedirectStandardError $errLog `
        -PassThru
    Add-Content -Path $pidFile -Value $proc.Id
    Write-Host "Started worker #$i (PID $($proc.Id)) -> $outLog"
}
