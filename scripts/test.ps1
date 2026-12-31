[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$failed = $false

& (Join-Path $PSScriptRoot 'build.ps1')
if ($LASTEXITCODE -ne 0) {
    Write-Host 'B04 TEST FAIL: build failed'
    exit 1
}

$selftestDir = Join-Path $root 'work\B04\selftest'
# selfTest() asserts defaults on a loaded ShellConfig; a leftover selftest dir
# makes the second run fail (showFps was saved as false). Start from clean state.
if (Test-Path -LiteralPath $selftestDir) { Remove-Item -Recurse -Force -LiteralPath $selftestDir }
$smokeDir = Join-Path $root 'work\B04\smoke'
& (Join-Path $PSScriptRoot 'run.ps1') -SelfTest -DataDir $selftestDir
if ($LASTEXITCODE -ne 0) { $failed = $true; Write-Host "self-test exit: $LASTEXITCODE" }
& (Join-Path $PSScriptRoot 'run.ps1') -Smoke -DataDir $smokeDir
if ($LASTEXITCODE -ne 0) { $failed = $true; Write-Host "smoke exit: $LASTEXITCODE" }

if ($failed) {
    Write-Host 'B04 SHELL TEST FAIL'
    exit 1
}
Write-Host 'B04 SHELL TEST PASS'
exit 0
