#requires -Version 5.1
<#
.SYNOPSIS
Builds the disposable Week 17 release database from the versioned release SQL.

.DESCRIPTION
Creates infoman1_week17_source from release/schema.sql, applies the migration,
loads the fictional seed, installs the report view and provisions the two
least-privilege application accounts.

The script is destructive BY DESIGN, so it refuses to run unless the database
name is exactly the dedicated Week 17 name and the server is the local
instance. It never reads DB_URL/DB_USER/DB_PASSWORD: those point at the
development database (infoman1_week8) and must not be reused here.

Prerequisites (environment variables, never committed):
    MYSQL_ROOT_PASSWORD      local MySQL administrator password
    WK17_RUNTIME_PASSWORD    password for wk17_runtime
    WK17_REPORT_PASSWORD     password for wk17_report

Example:
    . "$env:TEMP\opencode\week17-secrets.ps1"
    . "$env:TEMP\opencode\week16-secrets.ps1"   # MYSQL_ROOT_PASSWORD
    .\docs\week17\release_setup.ps1

Re-running the script rebuilds the disposable database from zero, which is how
a release rehearsal gets a known starting state.
#>
[CmdletBinding()]
param(
    [string]$MysqlExe = $env:MYSQL_EXE
)

$ErrorActionPreference = 'Stop'

$SourceDb    = 'infoman1_week17_source'
$RuntimeUser = 'wk17_runtime'
$ReportUser  = 'wk17_report'

if ($SourceDb -ne 'infoman1_week17_source') {
    throw "Refusing to run: unexpected database name '$SourceDb'."
}

if (-not $MysqlExe) {
    $MysqlExe = 'C:\Program Files\MySQL\MySQL Server 9.7\bin\mysql.exe'
}
if (-not (Test-Path $MysqlExe)) {
    throw "mysql.exe not found. Set MYSQL_EXE or install MySQL. Tried: $MysqlExe"
}

$rootPassword = $env:MYSQL_ROOT_PASSWORD
if (-not $rootPassword) {
    throw 'MYSQL_ROOT_PASSWORD is not set. Refusing to touch the server.'
}
$runtimePassword = $env:WK17_RUNTIME_PASSWORD
if (-not $runtimePassword) {
    throw 'WK17_RUNTIME_PASSWORD is not set.'
}
$reportPassword = $env:WK17_REPORT_PASSWORD
if (-not $reportPassword) {
    throw 'WK17_REPORT_PASSWORD is not set.'
}

$releaseDir = Join-Path $PSScriptRoot 'release'

function Invoke-Sql {
    param([string]$Database, [string]$File)
    $sql = Get-Content $File -Raw
    if ($Database) {
        $sql | & $MysqlExe -h 127.0.0.1 -P 3307 -u root $Database
    } else {
        $sql | & $MysqlExe -h 127.0.0.1 -P 3307 -u root
    }
    if ($LASTEXITCODE -ne 0) {
        throw "MySQL failed ($LASTEXITCODE) while applying $File"
    }
}

# Create or rebuild only the dedicated disposable database.
$env:MYSQL_PWD = $rootPassword
"DROP DATABASE IF EXISTS $SourceDb; CREATE DATABASE $SourceDb CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;" |
    & $MysqlExe -h 127.0.0.1 -P 3307 -u root
if ($LASTEXITCODE -ne 0) { throw 'Could not create the disposable database.' }

# Install objects in the documented order.
Invoke-Sql -Database $SourceDb -File (Join-Path $releaseDir 'schema.sql')
Invoke-Sql -Database $SourceDb -File (Join-Path $releaseDir 'migrations\001_add_salary_changes_employee_changed.sql')
Invoke-Sql -Database $SourceDb -File (Join-Path $releaseDir 'seed.sql')
Invoke-Sql -Database $SourceDb -File (Join-Path $releaseDir 'views.sql')

# Provision the runtime and report accounts from the sanitized template.
$grantSql = Get-Content (Join-Path $releaseDir 'access_control.sql') -Raw
$grantSql = $grantSql.Replace('<DB_NAME>', $SourceDb).
    Replace('<RUNTIME_USER>', $RuntimeUser).
    Replace('<REPORT_USER>', $ReportUser).
    Replace('<RUNTIME_PASSWORD>', $runtimePassword).
    Replace('<REPORT_PASSWORD>', $reportPassword)
$grantSql | & $MysqlExe -h 127.0.0.1 -P 3307 -u root
if ($LASTEXITCODE -ne 0) { throw 'Could not provision the least-privilege accounts.' }

Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue

# Expected invariants; fail loudly if the install drifted.
$checkSql = @"
SELECT
  (SELECT COUNT(*) FROM department)      AS departments,
  (SELECT COUNT(*) FROM employee)        AS employees,
  (SELECT COUNT(*) FROM salary_changes)  AS ledger_rows,
  (SELECT ROUND(SUM(salary), 2) FROM employee) AS payroll;
SELECT
  COUNT(*) AS view_rows,
  ROUND(SUM(current_salary), 2) AS view_salary,
  ROUND(SUM(ledger_total), 2)   AS ledger_total,
  ROUND(SUM(drift), 2)          AS drift
FROM v_employee_salary;
"@

$env:MYSQL_PWD = $rootPassword
$output = $checkSql | & $MysqlExe -h 127.0.0.1 -P 3307 -u root --batch --raw $SourceDb
Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue
Write-Output $output

$text = ($output -join "`n")
if ($text -notmatch '6\s+8\s+11\s+50900\.00') {
    throw 'Unexpected domain counts after install. Expected 6 departments / 8 employees / 11 ledger rows / 50900.00.'
}
if ($text -notmatch '8\s+50900\.00\s+50900\.00\s+0\.00') {
    throw 'Unexpected report view result after install.'
}

Write-Output ''
Write-Output "Release database '$SourceDb' installed."
Write-Output "Runtime account: $RuntimeUser@localhost (DML on domain tables, SELECT on auth_user)"
Write-Output "Report account:  $ReportUser@localhost (SELECT on v_employee_salary only)"
Write-Output ''
Write-Output 'Next: run docs/week17/provision_users.ps1 against the packaged jar, then start the app.'
