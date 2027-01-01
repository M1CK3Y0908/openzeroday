#requires -Version 5.1
<#
  Compile and run tools/deobf/StringSiteInventory.java (static, read-only inventory of
  string-decryption-related sites in work/B02/ZeroDay.jar).

  Reusable:
    powershell -ExecutionPolicy Bypass -File tools\deobf\run_string_inventory.ps1
  Optional overrides:
    -Jar work\B02\ZeroDay.jar -OutDir work\deobf\rd\inventory -SrcDir src\main\java\zeroday
    -JdkBin "C:\Program Files\Java\jdk-17\bin"
#>
param(
    [string]$Jar = "work\B02\ZeroDay.jar",
    [string]$OutDir = "work\deobf\rd\inventory",
    [string]$SrcDir = "src\main\java\zeroday",
    [string]$JdkBin = "C:\Program Files\Java\jdk-17\bin"
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Set-Location $root
$asm = @(
    "work\tools\asm-9.7.1.jar",
    "work\tools\asm-tree-9.7.1.jar",
    "work\tools\asm-analysis-9.7.1.jar"
) | ForEach-Object { (Resolve-Path $_).Path }
$cpAsm = $asm -join ';'
$classes = Join-Path $OutDir "_build\classes"
New-Item -ItemType Directory -Force -Path $classes | Out-Null
& (Join-Path $JdkBin "javac.exe") -encoding UTF-8 -Xlint:none -cp $cpAsm -d $classes "tools\deobf\StringSiteInventory.java"
if ($LASTEXITCODE -ne 0) { throw "javac failed (exit $LASTEXITCODE)" }
$cp = (Resolve-Path $classes).Path + ";" + $cpAsm
& (Join-Path $JdkBin "java.exe") -Xmx2g -cp $cp StringSiteInventory $Jar $OutDir $SrcDir
if ($LASTEXITCODE -ne 0) { throw "java failed (exit $LASTEXITCODE)" }
Write-Host "inventory written to $OutDir"
