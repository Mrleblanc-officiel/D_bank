# Demarre l'application independante DAOBANK Benchmark Studio (benchmark-ui) sous Windows.
# Usage : .\scripts\start-benchmark-studio.ps1

. (Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) "_common.ps1")
$null = Assert-Jdk21

Write-Host "Demarrage de DAOBANK Benchmark Studio..."
$coreJar = Join-Path $RepoRoot "benchmark-core\target\benchmark-core-1.0-SNAPSHOT.jar"
if (-not (Test-Path $coreJar)) {
    Invoke-Mvnw @("-B", "-q", "-pl", "benchmark-core", "-am", "-DskipTests", "install")
}
Invoke-Mvnw @("-B", "-pl", "benchmark-ui", "javafx:run")
