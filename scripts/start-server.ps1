# Demarre le serveur bancaire gRPC DAOBANK sous Windows (port par defaut : 50051).
# Usage : .\scripts\start-server.ps1 [-Port 50051]
param([int]$Port = 0)

. (Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) "_common.ps1")
$javaBin = Assert-Jdk21
$cp = Get-RuntimeClasspath "bank-server"

if ($Port -gt 0) {
    $env:BANK_PORT = "$Port"
}

& $javaBin -cp $cp com.banque.BankServer
exit $LASTEXITCODE
