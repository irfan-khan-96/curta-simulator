# Launches the Curta Type II simulator. Gradle 8.1 needs a JDK 17-20, so prefer an installed JDK 17.
$ErrorActionPreference = 'Stop'

function Test-Jdk([string]$path) {
    return $path -and (Test-Path (Join-Path $path 'bin\javac.exe'))
}

$jdk = Get-ChildItem 'C:\Program Files\Java', 'C:\Program Files\Eclipse Adoptium' -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue |
    Where-Object { Test-Jdk $_.FullName } | Select-Object -First 1
if ($jdk) {
    $env:JAVA_HOME = $jdk.FullName
} elseif (-not (Test-Jdk $env:JAVA_HOME)) {
    throw 'A JDK 17 is required. Install one or point JAVA_HOME at it.'
}

& (Join-Path $PSScriptRoot 'gradlew.bat') -p $PSScriptRoot run --console=plain -q
