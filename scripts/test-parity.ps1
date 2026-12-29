[CmdletBinding()]
param(
    [ValidateSet('reference', 'candidate')]
    [string]$Target,
    [string]$Case,
    [string]$Out,
    [switch]$SelfTest,
    [switch]$List,
    [switch]$P0
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$harness = Join-Path $root 'parity\run_parity.py'
$python = (Get-Command python -ErrorAction SilentlyContinue)
if (-not $python) {
    Write-Error 'python was not found on PATH'
    exit 3
}

$argv = @($harness)
if ($SelfTest) {
    $argv += 'selftest'
    if ($Out) { $argv += @('--out', $Out) }
}
elseif ($List) {
    $argv += 'list'
    if ($P0) { $argv += @('--priority', 'P0') }
}
elseif ($Target) {
    $argv += @('run', '--target', $Target)
    if ($Case) { $argv += @('--case', $Case) }
    if ($P0) { $argv += @('--priority', 'P0') }
    if ($Out) { $argv += @('--out', $Out) }
}
else {
    Write-Host 'Usage:'
    Write-Host '  scripts/test-parity.ps1 -List [-P0]'
    Write-Host '  scripts/test-parity.ps1 -SelfTest [-Out <json>]'
    Write-Host '  scripts/test-parity.ps1 -Target reference|candidate [-Case <id>] [-P0] [-Out <json>]'
    Write-Host 'Exit codes: 0=pass/list, 1=compare FAIL, 2=BLOCKED, 3=usage'
    exit 3
}

& $python.Source @argv
exit $LASTEXITCODE
