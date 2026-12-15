$ErrorActionPreference = 'Stop'

$backendRoot = $PSScriptRoot

function Resolve-BackendPath {
    param(
        [string]$ConfiguredPath,
        [string]$DefaultPath
    )

    $path = if ([string]::IsNullOrWhiteSpace($ConfiguredPath)) {
        $DefaultPath
    } else {
        $ConfiguredPath
    }

    if ([System.IO.Path]::IsPathRooted($path)) {
        return [System.IO.Path]::GetFullPath($path)
    }

    return [System.IO.Path]::GetFullPath((Join-Path $backendRoot $path))
}

$certificatePath = Resolve-BackendPath `
    -ConfiguredPath $env:PLATINUM_TRACKER_TLS_CERT_FILE `
    -DefaultPath 'dev-certs\platinumtracker.pem'
$privateKeyPath = Resolve-BackendPath `
    -ConfiguredPath $env:PLATINUM_TRACKER_TLS_KEY_FILE `
    -DefaultPath 'dev-certs\platinumtracker-key.pem'

if (-not (Test-Path -LiteralPath $certificatePath -PathType Leaf)) {
    throw "HTTPS certificate not found at '$certificatePath'. Follow the Local HTTPS setup in docs/local-https-development.md."
}

if (-not (Test-Path -LiteralPath $privateKeyPath -PathType Leaf)) {
    throw "HTTPS private key not found at '$privateKeyPath'. Follow the Local HTTPS setup in docs/local-https-development.md."
}

$pythonPath = Join-Path $backendRoot '.venv\Scripts\python.exe'
if (-not (Test-Path -LiteralPath $pythonPath -PathType Leaf)) {
    $pythonCommand = Get-Command python -ErrorAction SilentlyContinue
    if ($null -eq $pythonCommand) {
        throw 'Python was not found. Activate the existing backend environment or install the backend requirements before starting Uvicorn.'
    }
    $pythonPath = $pythonCommand.Source
}

Push-Location $backendRoot
try {
    & $pythonPath -m uvicorn app.main:app `
        --host 127.0.0.1 `
        --port 8000 `
        --ssl-certfile $certificatePath `
        --ssl-keyfile $privateKeyPath
    $uvicornExitCode = $LASTEXITCODE
} finally {
    Pop-Location
}

exit $uvicornExitCode
