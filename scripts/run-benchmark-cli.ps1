# Execute le moteur de benchmark gRPC en ligne de commande sous Windows (saisie masquee).
# Usage : .\scripts\run-benchmark-cli.ps1 <hote> <identifiant> <scenario> [options]
param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$CliArgs
)

. (Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) "_common.ps1")
$javaBin = Assert-Jdk21
$cp = Get-RuntimeClasspath "benchmark-core"

& $javaBin -cp $cp com.banque.benchmark.core.cli.BenchmarkCli @CliArgs
exit $LASTEXITCODE
