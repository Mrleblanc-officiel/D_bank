# Initialise les donnees de demonstration H2 sous Windows (arreter BankServer avant).
# Usage recommande (saisie masquee) : .\scripts\seed-demo.ps1
param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$ExtraArgs
)

. (Join-Path (Split-Path -Parent $MyInvocation.MyCommand.Path) "_common.ps1")
$javaBin = Assert-Jdk21
$cp = Get-RuntimeClasspath "bank-server"

& $javaBin -cp $cp com.banque.db.SeedDemoData @ExtraArgs
exit $LASTEXITCODE
