# Builds and starts the Tomasulo / regular-pipeline GUI.
#   .\run-gui.ps1                 (finds a JDK 21+ automatically)
#   .\run-gui.ps1 -JavaHome 'C:\path\to\jdk-25'
param([string]$JavaHome)

$ErrorActionPreference = 'Stop'
Set-Location -Path $PSScriptRoot

function Get-JavaMajor([string]$javac) {
    $v = (& $javac -version 2>&1 | Out-String).Trim()
    if ($v -match 'javac (\d+)') { return [int]$Matches[1] }
    return 0
}

$candidates = @()
if ($JavaHome) { $candidates += (Join-Path $JavaHome 'bin\javac.exe') }
if ($env:JAVA_HOME) { $candidates += (Join-Path $env:JAVA_HOME 'bin\javac.exe') }
$onPath = Get-Command javac -ErrorAction SilentlyContinue
if ($onPath) { $candidates += $onPath.Source }
# JDK bundled with the VS Code "Language Support for Java" (Red Hat) extension
$candidates += Get-ChildItem "$env:USERPROFILE\.vscode\extensions\redhat.java-*\jre\*\bin\javac.exe" -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | ForEach-Object { $_.FullName }
$candidates += Get-ChildItem "C:\Program Files\Java\jdk-*\bin\javac.exe", "C:\Program Files\Eclipse Adoptium\jdk-*\bin\javac.exe",
        "$env:USERPROFILE\.jdks\*\bin\javac.exe" -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName }

$javac = $null
foreach ($c in $candidates) {
    if ($c -and (Test-Path $c) -and ((Get-JavaMajor $c) -ge 21)) { $javac = $c; break }
}
if (-not $javac) {
    Write-Host 'No JDK 21 or newer was found. Install one (e.g. Temurin 25) or pass -JavaHome.' -ForegroundColor Red
    exit 1
}
$java = Join-Path (Split-Path $javac) 'java.exe'
Write-Host "Using $javac"

$sources = Get-ChildItem -Path src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
if (Test-Path build) { Remove-Item -Recurse -Force build }
New-Item -ItemType Directory -Force build | Out-Null
& $javac -encoding UTF-8 -d build $sources
if ($LASTEXITCODE -ne 0) { Write-Host 'Compilation failed.' -ForegroundColor Red; exit 1 }

Write-Host 'Starting the GUI...'
& $java -cp build gui.App
