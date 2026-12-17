[CmdletBinding()]
param(
    [string]$EnvFile,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$MavenArgs
)

$ErrorActionPreference = 'Stop'
$backendDir = Split-Path -Parent $MyInvocation.MyCommand.Path

if ([string]::IsNullOrWhiteSpace($EnvFile)) {
    $EnvFile = Join-Path $backendDir 'dev.env'
}
if (-not (Test-Path -LiteralPath $EnvFile)) {
    $fallback = Join-Path $backendDir 'dev.env.example'
    if (-not (Test-Path -LiteralPath $fallback)) {
        throw "Env file not found: $EnvFile (and no dev.env.example fallback)"
    }
    Write-Host "[dev-run] $EnvFile not found; using dev.env.example."
    $EnvFile = $fallback
}

$resolvedEnv = (Resolve-Path -LiteralPath $EnvFile).Path
$applied = 0
$lineNo = 0
foreach ($rawLine in Get-Content -LiteralPath $resolvedEnv -Encoding UTF8) {
    $lineNo++
    $line = $rawLine.Trim()
    if ($line.Length -eq 0 -or $line.StartsWith('#')) { continue }
    $eq = $line.IndexOf('=')
    if ($eq -lt 1) {
        throw "Invalid env line $lineNo in $resolvedEnv (expected KEY=VALUE)"
    }
    $name = $line.Substring(0, $eq).Trim()
    if ($name -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') {
        throw "Invalid env name '$name' at line $lineNo"
    }
    $value = $line.Substring($eq + 1).Trim()
    if ($value.Length -ge 2 -and (
            ($value.StartsWith('"') -and $value.EndsWith('"')) -or
            ($value.StartsWith("'") -and $value.EndsWith("'")))) {
        $value = $value.Substring(1, $value.Length - 2)
    }
    # Precedence: already-exported process env > env file > application.yml defaults.
    if ($null -eq [Environment]::GetEnvironmentVariable($name, 'Process')) {
        [Environment]::SetEnvironmentVariable($name, $value, 'Process')
        $applied++
    }
}

$port = if ($env:SERVER_PORT) { $env:SERVER_PORT } else { '8080' }
$rate = if ($env:RATE_LIMIT_ENABLED) { $env:RATE_LIMIT_ENABLED } else { 'default' }
$codeMode = if ([string]::IsNullOrWhiteSpace($env:PHONE_CODE_FIXED_CODE)) {
    'random (printed to this terminal)'
} else {
    'fixed test code'
}
Write-Host "[dev-run] env file: $resolvedEnv"
Write-Host "[dev-run] applied $applied value(s); port=$port rate_limit=$rate phone_code=$codeMode"
Write-Host "[dev-run] starting: mvn -DskipTests spring-boot:run"

Push-Location $backendDir
try {
    & mvn -DskipTests spring-boot:run @MavenArgs
    $code = $LASTEXITCODE
} finally {
    Pop-Location
}
exit $code
