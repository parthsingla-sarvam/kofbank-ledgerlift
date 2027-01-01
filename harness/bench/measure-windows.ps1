param(
    [Parameter(Mandatory = $true)][string]$OutFile,
    [Parameter(Mandatory = $true)][string]$ErrFile,
    [Parameter(Mandatory = $true)][string]$RssFile,
    [Parameter(Mandatory = $true)][string]$WallFile
)

# Runs one benchmark command on Windows and reports the child process peak
# working set plus elapsed wall time. MSYS /usr/bin/time reports the MSYS
# wrapper's own RSS for native Windows children, so the benchmark harness uses
# this helper on MINGW/MSYS/Cygwin instead.
$ErrorActionPreference = 'Stop'
$cmdFile = $env:BENCH_CMD_FILE
if (-not $cmdFile) { Write-Error "BENCH_CMD_FILE is not set"; exit 2 }
$cmd = @(Get-Content -LiteralPath $cmdFile | ForEach-Object { $_.TrimEnd("`r") })
if ($cmd.Count -lt 1) { Write-Error "empty command"; exit 2 }

$exe = $cmd[0]
$quoted = @()
if ($cmd.Count -gt 1) {
    foreach ($a in $cmd[1..($cmd.Count - 1)]) {
        if ($a -match '[\s"]') {
            $quoted += '"' + ($a -replace '"', '\"') + '"'
        } else {
            $quoted += $a
        }
    }
}

$psi = New-Object System.Diagnostics.ProcessStartInfo
$psi.FileName = $exe
$psi.Arguments = ($quoted -join ' ')
$psi.UseShellExecute = $false
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$psi.CreateNoWindow = $true

$p = New-Object System.Diagnostics.Process
$p.StartInfo = $psi
$sw = [System.Diagnostics.Stopwatch]::StartNew()
[void]$p.Start()
$outTask = $p.StandardOutput.ReadToEndAsync()
$errTask = $p.StandardError.ReadToEndAsync()

$peak = 0
while (-not $p.HasExited) {
    try {
        $p.Refresh()
        $ws = $p.PeakWorkingSet64
        if ($ws -gt $peak) { $peak = $ws }
    } catch {}
    Start-Sleep -Milliseconds 5
}
$sw.Stop()
$p.WaitForExit()
$rc = $p.ExitCode

$utf8 = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($OutFile, $outTask.Result, $utf8)
[System.IO.File]::WriteAllText($ErrFile, $errTask.Result, $utf8)
$kb = [int64]($peak / 1024)
[System.IO.File]::WriteAllText($RssFile, "`tMaximum resident set size (kbytes): $kb`n", $utf8)
$us = [int64]($sw.Elapsed.TotalMilliseconds * 1000.0)
[System.IO.File]::WriteAllText($WallFile, "$us`n", $utf8)
exit $rc
