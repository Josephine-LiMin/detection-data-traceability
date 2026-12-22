param([switch]$Model)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
if ($Model) {
    & .\.venv\Scripts\python.exe model/server.py
} else {
    if (!(Test-Path target/trace-1.jar)) { throw 'Build first: mvn package' }
    & java -jar target/trace-1.jar --spring.profiles.active=demo
}
exit $LASTEXITCODE
