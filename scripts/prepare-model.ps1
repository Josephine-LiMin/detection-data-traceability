param([string]$Revision='main')
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
if (!(Test-Path .venv/Scripts/python.exe)) {
    py -3.12 -m venv .venv
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
}
$python = '.\.venv\Scripts\python.exe'
& $python -m pip install --index-url https://download.pytorch.org/whl/cpu torch==2.7.1+cpu
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& $python -m pip install -r model/requirements.txt
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& $python model/download.py $Revision
exit $LASTEXITCODE
