#requires -Version 5.1
<#
.SYNOPSIS
Creates the two application logins in a Week 17 release database.

.DESCRIPTION
Runs the packaged application with the one-off "provision" profile against the
disposable release database. The application writes BCrypt hashes; this script
never stores a plain password in a tracked file.

Prerequisites:
    MYSQL_ROOT_PASSWORD      maintainer connection for provisioning
    WK17_READER_PASSWORD     local test password
    WK17_MANAGER_PASSWORD    local test password
    A built jar at target\taskmanager-0.0.1-SNAPSHOT.jar
#>
[CmdletBinding()]
param(
    [string]$Database = 'infoman1_week17_source',
    [string]$Jar = 'target\taskmanager-0.0.1-SNAPSHOT.jar'
)

$ErrorActionPreference = 'Stop'

if ($Database -ne 'infoman1_week17_source' -and $Database -ne 'infoman1_week17_restore') {
    throw "Refusing to run: unexpected database name '$Database'."
}

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$jarPath = Join-Path $repoRoot $Jar
if (-not (Test-Path $jarPath)) {
    throw "Jar not found: $jarPath. Run .\mvnw.cmd -DskipTests package first."
}

if (-not $env:MYSQL_ROOT_PASSWORD) { throw 'MYSQL_ROOT_PASSWORD is not set.' }
if (-not $env:WK17_READER_PASSWORD) { throw 'WK17_READER_PASSWORD is not set.' }
if (-not $env:WK17_MANAGER_PASSWORD) { throw 'WK17_MANAGER_PASSWORD is not set.' }

$env:DB_URL = "jdbc:mysql://127.0.0.1:3307/${Database}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
$env:DB_USER = 'root'
$env:DB_PASSWORD = $env:MYSQL_ROOT_PASSWORD
$env:PROVISION_READER_PASSWORD = $env:WK17_READER_PASSWORD
$env:PROVISION_MANAGER_PASSWORD = $env:WK17_MANAGER_PASSWORD

& java -jar $jarPath --spring.profiles.active=provision
if ($LASTEXITCODE -ne 0) {
    throw "Provisioning failed with exit code $LASTEXITCODE."
}

Write-Output 'Application users provisioned: reader (READER) and manager (MANAGER).'
