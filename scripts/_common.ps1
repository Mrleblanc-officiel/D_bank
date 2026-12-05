# Fonctions communes aux scripts PowerShell de DAOBANK (Windows 10 / Windows 11)
$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = (Resolve-Path (Join-Path $ScriptDir "..")).Path
Set-Location $RepoRoot

function Resolve-JavaBin {
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME "bin\java.exe"
        if (Test-Path $candidate) { return $candidate }
    }
    $cmd = Get-Command java -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    throw "ERREUR : Java introuvable. Installez JDK 21 (ex. Eclipse Temurin 21) et ajoutez-le au PATH ou definissez JAVA_HOME."
}

function Assert-Jdk21 {
    $javaBin = Resolve-JavaBin
    $prevPref = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    $versionOutput = (& $javaBin -version 2>&1) | Out-String
    $ErrorActionPreference = $prevPref

    if ($versionOutput -match '"(\d+)(\.\d+)?') {
        $major = [int]$Matches[1]
        if ($major -ge 21) {
            return $javaBin
        }
    }
    throw "ERREUR : JDK 21 ou superieur requis. Version detectee : $versionOutput"
}

function Invoke-Mvnw {
    param([string[]]$MvnArgs)
    $mvnwCmd = Join-Path $RepoRoot "mvnw.cmd"
    if (-not (Test-Path $mvnwCmd)) {
        throw "ERREUR : Maven Wrapper (mvnw.cmd) introuvable a la racine $RepoRoot."
    }
    & $mvnwCmd @MvnArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Echec Maven (code $LASTEXITCODE)."
    }
}

function Get-RuntimeClasspath {
    param([string]$ModuleName)
    $moduleDir = Join-Path $RepoRoot $ModuleName
    $cpFile = Join-Path $moduleDir "target\runtime.cp"
    $jarFile = Join-Path $moduleDir "target\$ModuleName-1.0-SNAPSHOT.jar"

    if (-not (Test-Path $jarFile)) {
        Write-Host "Compilation initiale du module '$ModuleName' (et de ses dependances)..."
        Invoke-Mvnw @("-B", "-q", "-pl", $ModuleName, "-am", "-DskipTests", "package")
    }
    $needBuildCp = -not (Test-Path $cpFile)
    if (-not $needBuildCp) {
        $cpTime = (Get-Item $cpFile).LastWriteTimeUtc
        $modPomTime = (Get-Item (Join-Path $moduleDir "pom.xml")).LastWriteTimeUtc
        $rootPomTime = (Get-Item (Join-Path $RepoRoot "pom.xml")).LastWriteTimeUtc
        if ($modPomTime -gt $cpTime -or $rootPomTime -gt $cpTime) {
            $needBuildCp = $true
        }
    }
    if ($needBuildCp) {
        Invoke-Mvnw @("-B", "-q", "-pl", $ModuleName, "dependency:build-classpath", "-Dmdep.includeScope=runtime", "-Dmdep.outputFile=$cpFile")
    }
    $depsCp = (Get-Content -Raw $cpFile).Trim()
    return "$depsCp;$jarFile"
}
