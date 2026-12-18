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

$useLocalSettings = -not (Test-Path Env:AUTH_BASE_URL) -and -not (Test-Path Env:ALLOWED_HOSTS)
Push-Location $backendRoot
try {
    # Leave explicit settings (including partial configuration) for backend validation.
    if ($useLocalSettings) {
        $env:AUTH_BASE_URL = 'https://10.0.2.2:8000'
        $env:ALLOWED_HOSTS = '10.0.2.2,localhost,127.0.0.1'
    }
    & $pythonPath -m uvicorn app.main:app `
        --no-proxy-headers `
        --host 127.0.0.1 `
        --port 8000 `
        --ssl-certfile $certificatePath `
        --ssl-keyfile $privateKeyPath
    $uvicornExitCode = $LASTEXITCODE
} finally {
    if ($useLocalSettings) {
        $env:AUTH_BASE_URL = $null
        $env:ALLOWED_HOSTS = $null
    }
    Pop-Location
}

exit $uvicornExitCode
