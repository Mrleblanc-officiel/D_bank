# Demarre le client bancaire JavaFX DAOBANK sous Windows.
# Usage : .\scripts\start-client.ps1 [-ServerHost 192.168.1.20] [-Port 50051]
param(
    [string]$ServerHost = "",
    [int]$Port = 0
)

. (Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) "_common.ps1")
$null = Assert-Jdk21

if ($ServerHost) { $env:BANK_HOST = $ServerHost }
if ($Port -gt 0) { $env:BANK_PORT = "$Port" }

$targetHost = if ($env:BANK_HOST) { $env:BANK_HOST } else { "localhost" }
$targetPort = if ($env:BANK_PORT) { $env:BANK_PORT } else { "50051" }
Write-Host "Demarrage du client JavaFX DAOBANK (cible : ${targetHost}:${targetPort})..."

$protoJar = Join-Path $RepoRoot "bank-proto\target\bank-proto-1.0-SNAPSHOT.jar"
if (-not (Test-Path $protoJar)) {
    Invoke-Mvnw @("-B", "-q", "-pl", "bank-proto", "-DskipTests", "install")
}
Invoke-Mvnw @("-B", "-pl", "bank-client", "javafx:run")
