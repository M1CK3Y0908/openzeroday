[CmdletBinding()]
param(
    [string]$DataDir,
    [switch]$SelfTest,
    [switch]$Smoke
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$jar = Join-Path $root 'build\OpenZeroDay.jar'
if (-not (Test-Path -LiteralPath $jar)) {
    & (Join-Path $PSScriptRoot 'build.ps1')
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

function Find-Java {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += (Join-Path $env:JAVA_HOME 'bin\java.exe') }
    $candidates += @(
        'C:\Program Files\Java\jre1.8.0_481\bin\java.exe',
        'C:\Program Files\Java\jre1.8.0_202\bin\java.exe',
        'C:\Program Files\Java\jdk1.8.0_202\bin\java.exe',
        'C:\Program Files\Java\jdk-17\bin\java.exe'
    )
    $onPath = Get-Command java -ErrorAction SilentlyContinue
    if ($onPath) { $candidates += $onPath.Source }
    foreach ($c in $candidates) {
        if ($c -and (Test-Path -LiteralPath $c)) { return $c }
    }
    return $null
}

$java = Find-Java
if (-not $java) { Write-Error 'java runtime not found'; exit 3 }

$argv = @('-jar', $jar)
if ($DataDir) { $argv += @('--data-dir', $DataDir) }
if ($SelfTest) { $argv += '--self-test' }
if ($Smoke) { $argv += '--smoke' }

Write-Host "java: $java"
& $java @argv
exit $LASTEXITCODE
