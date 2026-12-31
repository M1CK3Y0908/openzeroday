[CmdletBinding()]
param([switch]$Clean)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

function Find-JdkTool([string]$name) {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += (Join-Path $env:JAVA_HOME "bin\$name.exe") }
    $candidates += @(
        'C:\Program Files\Java\jdk1.8.0_202\bin\' + $name + '.exe',
        'C:\Program Files\Java\jdk-17\bin\' + $name + '.exe'
    )
    $onPath = Get-Command $name -ErrorAction SilentlyContinue
    if ($onPath) { $candidates += $onPath.Source }
    foreach ($c in $candidates) {
        if ($c -and (Test-Path -LiteralPath $c)) { return $c }
    }
    return $null
}

$javac = Find-JdkTool 'javac'
$jar = Find-JdkTool 'jar'
if (-not $javac -or -not $jar) {
    Write-Error 'JDK not found: set JAVA_HOME or put javac/jar on PATH (JDK 8 or newer).'
    exit 3
}

$classes = Join-Path $root 'build\classes'
$outJar = Join-Path $root 'build\OpenZeroDay.jar'
if ($Clean -and (Test-Path -LiteralPath $classes)) { Remove-Item -Recurse -Force -LiteralPath $classes }
New-Item -ItemType Directory -Force -Path $classes | Out-Null
# B04 shell build: only the shell package is compiled here. The D01 restored
# decompiler tree under src\main\java\zeroday is local-only (ignored) and is
# checked by tools\deobf\verify_restored.py, not by this shell build.
$sources = @(Get-ChildItem -LiteralPath (Join-Path $root 'src\main\java\org\openzeroday\shell') -Recurse -Filter *.java |
    Sort-Object FullName | ForEach-Object { $_.FullName })
if ($sources.Count -eq 0) {
    Write-Error 'no Java sources found under src\main\java'
    exit 1
}

Write-Host "javac: $javac"
& $javac -encoding UTF-8 -d $classes @sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& $jar cfe $outJar 'org.openzeroday.shell.Main' -C $classes .
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host "built: $outJar"
exit 0
