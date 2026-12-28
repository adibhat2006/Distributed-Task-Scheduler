$pidFile = Join-Path $PSScriptRoot "..\target\worker-logs\worker-pids.txt"
if (-not (Test-Path $pidFile)) {
    Write-Host "No worker-pids.txt found."
    exit 0
}

foreach ($line in Get-Content $pidFile) {
    $pidValue = $line.Trim()
    if ($pidValue -match '^\d+$') {
        $proc = Get-Process -Id ([int]$pidValue) -ErrorAction SilentlyContinue
        if ($proc) {
            Stop-Process -Id $proc.Id
            Write-Host "Stopped worker PID $($proc.Id)"
        }
    }
}

Remove-Item $pidFile -Force
