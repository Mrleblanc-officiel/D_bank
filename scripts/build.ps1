# Compile et installe tous les modules DAOBANK avec Maven Wrapper sous Windows.
# Usage : .\scripts\build.ps1 [-SkipTests]
param([switch]$SkipTests)

. (Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) "_common.ps1")
$null = Assert-Jdk21

Write-Host "=== DAOBANK : compilation et tests via Maven Wrapper ==="
$mvnArgs = @("-B", "clean", "install")
if ($SkipTests) { $mvnArgs += "-DskipTests" }
Invoke-Mvnw $mvnArgs
