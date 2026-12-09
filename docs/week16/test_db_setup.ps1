#requires -Version 5.1
<#
.SYNOPSIS
Builds the disposable MySQL database used by the Week 16 tests.

.DESCRIPTION
Creates webdev2_week16_test from the real schema, adds two least-privilege
accounts, loads fictional seed data and installs one test-only trigger.

The script is destructive BY DESIGN, so it refuses to run unless the database
name is exactly the dedicated test name and the server is the local instance.
It never reads DB_URL/DB_USER/DB_PASSWORD: those point at the development
database and must not be reused here.

Prerequisites (environment variables, never committed):
    MYSQL_ROOT_PASSWORD     local MySQL administrator password
    TEST_DB_PASSWORD        password for webdev2_test (runtime account)
    TEST_REPORT_PASSWORD    password for webdev2_report (report account)

Example:
    $env:MYSQL_ROOT_PASSWORD = '<local>'
    $env:TEST_DB_PASSWORD    = '<local>'
    $env:TEST_REPORT_PASSWORD = '<local>'
    .\docs\week16\test_db_setup.ps1

Re-running the script rebuilds the database from zero, which is how a test run
gets a known starting state.
#>
[CmdletBinding()]
param(
    [string]$MysqlExe = $env:MYSQL_EXE
)

$ErrorActionPreference = 'Stop'

# ---------------------------------------------------------------------------
# 0. Safety rails
# ---------------------------------------------------------------------------
$TestDb      = 'webdev2_week16_test'
$RuntimeUser = 'webdev2_test'
$ReportUser  = 'webdev2_report'

if ($TestDb -ne 'webdev2_week16_test') {
    throw "Refusing to run: unexpected test database name '$TestDb'."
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

$testPassword = $env:TEST_DB_PASSWORD
if (-not $testPassword) {
    throw 'TEST_DB_PASSWORD is not set.'
}

$reportPassword = $env:TEST_REPORT_PASSWORD
if (-not $reportPassword) {
    throw 'TEST_REPORT_PASSWORD is not set.'
}

# docs/week16 -> docs -> repository root
$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)

$schemaFile   = Join-Path $repoRoot 'docs\week13\schema.sql'
$seedFile     = Join-Path $repoRoot 'docs\week16\test_seed.sql'
$viewFile     = Join-Path $repoRoot 'docs\week13\view.sql'
$securityFile = Join-Path $repoRoot 'docs\week15\schema_security.sql'
$triggerFile  = Join-Path $repoRoot 'docs\week16\rollback_trigger.sql'

foreach ($file in @($schemaFile, $seedFile, $viewFile, $securityFile, $triggerFile)) {
    if (-not (Test-Path $file)) {
        throw "Missing SQL file: $file"
    }
}

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------
function ConvertTo-SqlLiteral {
    param([string]$Value)
    return $Value.Replace("'", "''")
}

function Invoke-Mysql {
    param(
        [Parameter(Mandatory)][string]$User,
        [Parameter(Mandatory)][string]$Password,
        [string]$Database,
        [Parameter(Mandatory)][string]$Sql
    )

    $arguments = @('--default-character-set=utf8mb4', '-h', '127.0.0.1', '-P', '3307', '-u', $User)
    if ($Database) {
        $arguments += $Database
    }

    $env:MYSQL_PWD = $Password
    try {
        $output = $Sql | & $MysqlExe @arguments 2>&1
        $exitCode = $LASTEXITCODE
    }
    finally {
        Remove-Item Env:\MYSQL_PWD -ErrorAction SilentlyContinue
    }

    if ($exitCode -ne 0) {
        throw "mysql failed (exit $exitCode) as '$User' on '$Database':`n$($output -join "`n")"
    }

    return $output
}

function Assert-Denied {
    param(
        [string]$Label,
        [scriptblock]$Action
    )

    try {
        & $Action | Out-Null
    }
    catch {
        Write-Output "  [ok] $Label -> denied"
        return
    }

    throw "Expected '$Label' to be denied, but MySQL allowed it."
}

# ---------------------------------------------------------------------------
# 1. Database, accounts and grants (administrator connection)
# ---------------------------------------------------------------------------
$runtimeLiteral = ConvertTo-SqlLiteral $RuntimeUser
$reportLiteral  = ConvertTo-SqlLiteral $ReportUser
$testPwLiteral  = ConvertTo-SqlLiteral $testPassword
$reportPwLiteral = ConvertTo-SqlLiteral $reportPassword

$adminSql = @'
DROP DATABASE IF EXISTS __DB__;
CREATE DATABASE __DB__
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE USER IF NOT EXISTS '__RUNTIME__'@'localhost' IDENTIFIED BY '__TESTPW__';
ALTER USER '__RUNTIME__'@'localhost' IDENTIFIED BY '__TESTPW__';

CREATE USER IF NOT EXISTS '__REPORT__'@'localhost' IDENTIFIED BY '__REPORTPW__';
ALTER USER '__REPORT__'@'localhost' IDENTIFIED BY '__REPORTPW__';

REVOKE ALL PRIVILEGES, GRANT OPTION FROM '__RUNTIME__'@'localhost';
REVOKE ALL PRIVILEGES, GRANT OPTION FROM '__REPORT__'@'localhost';
'@

$adminSql = $adminSql.
    Replace('__DB__', $TestDb).
    Replace('__RUNTIME__', $runtimeLiteral).
    Replace('__REPORT__', $reportLiteral).
    Replace('__TESTPW__', $testPwLiteral).
    Replace('__REPORTPW__', $reportPwLiteral)

Write-Output "Creating $TestDb and two least-privilege accounts ..."
Invoke-Mysql -User 'root' -Password $rootPassword -Sql $adminSql | Out-Null

# ---------------------------------------------------------------------------
# 2. Objects, seed data and the rollback trigger
# ---------------------------------------------------------------------------
Write-Output 'Applying week13/schema.sql ...'
Invoke-Mysql -User 'root' -Password $rootPassword -Database $TestDb `
    -Sql (Get-Content $schemaFile -Raw) | Out-Null

Write-Output 'Applying week16/test_seed.sql ...'
Invoke-Mysql -User 'root' -Password $rootPassword -Database $TestDb `
    -Sql (Get-Content $seedFile -Raw) | Out-Null

Write-Output 'Applying week13/view.sql ...'
Invoke-Mysql -User 'root' -Password $rootPassword -Database $TestDb `
    -Sql (Get-Content $viewFile -Raw) | Out-Null

# schema_security.sql is written for infoman1_week8 and hr_app. Re-point it at
# the test database and test account rather than duplicating the table shape.
Write-Output 'Applying week15/schema_security.sql (re-pointed at the test DB) ...'
$securitySql = (Get-Content $securityFile -Raw).
    Replace('infoman1_week8', $TestDb).
    Replace("'hr_app'@'localhost'", "'$runtimeLiteral'@'localhost'")
Invoke-Mysql -User 'root' -Password $rootPassword -Database $TestDb -Sql $securitySql | Out-Null

# Grants come after the objects exist: MySQL refuses a grant on a table that
# is not there yet, so the order is database -> objects -> privileges.
$grantSql = @'
GRANT SELECT, INSERT, UPDATE, DELETE ON __DB__.department     TO '__RUNTIME__'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON __DB__.employee       TO '__RUNTIME__'@'localhost';
GRANT SELECT, INSERT, DELETE         ON __DB__.salary_changes TO '__RUNTIME__'@'localhost';
GRANT SELECT ON __DB__.v_employee_salary TO '__REPORT__'@'localhost';
'@

$grantSql = $grantSql.
    Replace('__DB__', $TestDb).
    Replace('__RUNTIME__', $runtimeLiteral).
    Replace('__REPORT__', $reportLiteral)

Write-Output 'Granting the least-privilege matrix ...'
Invoke-Mysql -User 'root' -Password $rootPassword -Database $TestDb -Sql $grantSql | Out-Null

Write-Output 'Installing the rollback trigger ...'
Invoke-Mysql -User 'root' -Password $rootPassword -Database $TestDb `
    -Sql (Get-Content $triggerFile -Raw) | Out-Null

# ---------------------------------------------------------------------------
# 3. Smoke checks: data, drift, trigger and the privilege boundary
# ---------------------------------------------------------------------------
Write-Output ''
Write-Output 'Smoke checks ...'

$identity = Invoke-Mysql -User 'root' -Password $rootPassword -Database $TestDb `
    -Sql 'SELECT DATABASE() AS db, CURRENT_USER() AS account, VERSION() AS version;'
Write-Output ($identity -join "`n")

$counts = Invoke-Mysql -User $RuntimeUser -Password $testPassword -Database $TestDb `
    -Sql @'
SELECT (SELECT COUNT(*) FROM department)     AS departments,
       (SELECT COUNT(*) FROM employee)       AS employees,
       (SELECT COUNT(*) FROM salary_changes) AS ledger_rows,
       (SELECT COUNT(*) FROM employee WHERE emp_code = 'E1001') AS marker_employee;
'@
Write-Output ($counts -join "`n")

$drift = Invoke-Mysql -User $ReportUser -Password $reportPassword -Database $TestDb `
    -Sql 'SELECT COUNT(*) AS view_rows, SUM(drift <> 0) AS drift_rows FROM v_employee_salary;'
Write-Output ($drift -join "`n")

$trigger = Invoke-Mysql -User 'root' -Password $rootPassword -Database $TestDb `
    -Sql "SELECT TRIGGER_NAME FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA = '$TestDb';"
Write-Output ($trigger -join "`n")

# Runtime account must not read the report view or change the schema.
Assert-Denied 'runtime SELECT on v_employee_salary' {
    Invoke-Mysql -User $RuntimeUser -Password $testPassword -Database $TestDb `
        -Sql 'SELECT COUNT(*) FROM v_employee_salary;'
}
Assert-Denied 'runtime CREATE TABLE' {
    Invoke-Mysql -User $RuntimeUser -Password $testPassword -Database $TestDb `
        -Sql 'CREATE TABLE should_not_exist (id INT);'
}

# Report account must not read the base tables.
Assert-Denied 'report SELECT on employee' {
    Invoke-Mysql -User $ReportUser -Password $reportPassword -Database $TestDb `
        -Sql 'SELECT COUNT(*) FROM employee;'
}

Write-Output ''
Write-Output "Test database $TestDb is ready."
Write-Output 'Expected seed: 6 departments, 8 employees, 11 ledger rows, 8 view rows, 0 drift.'
