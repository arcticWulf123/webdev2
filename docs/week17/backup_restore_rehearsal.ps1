#requires -Version 5.1
<#
.SYNOPSIS
Week 17 backup/restore rehearsal: dump the synthetic source, sanitize it, and
restore into a new empty target.

.DESCRIPTION
Uses two dedicated maintenance identities, never the application account and
never root for the routine dump/restore:
    wk17_backup    SELECT, SHOW VIEW, TRIGGER, LOCK TABLES on the source
    wk17_restore   CREATE, INSERT, ALTER, INDEX, REFERENCES, SELECT on the target

Safety boundaries:
    * only the two named disposable databases are touched;
    * the dump names the four tables explicitly, so the view is not imported;
    * the dump has no CREATE DATABASE / USE / DROP TABLE;
    * DEFINER clauses are stripped before restore;
    * the source database is never written to.

Prerequisites:
    MYSQL_ROOT_PASSWORD, WK17_RUNTIME_PASSWORD, WK17_REPORT_PASSWORD,
    WK17_BACKUP_PASSWORD, WK17_RESTORE_PASSWORD

Run:
    . "$env:TEMP\opencode\week17-secrets.ps1"
    . "$env:TEMP\opencode\week16-secrets.ps1"
    .\docs\week17\backup_restore_rehearsal.ps1
#>
[CmdletBinding()]
param(
    [string]$MysqlExe = $env:MYSQL_EXE,
    [string]$DumpExe = $env:MYSQLDUMP_EXE
)

$ErrorActionPreference = 'Stop'

$SourceDb = 'infoman1_week17_source'
$TargetDb = 'infoman1_week17_restore'
$RuntimeUser = 'wk17_runtime'
$ReportUser = 'wk17_report'
$BackupUser = 'wk17_backup'
$RestoreUser = 'wk17_restore'
# A restored database gets its own runtime/report identities. Reusing the
# source names would revoke the source grants, because the template starts with
# REVOKE ALL on each account.
$TargetRuntimeUser = 'wk17_restore_runtime'
$TargetReportUser = 'wk17_restore_report'

if ($SourceDb -ne 'infoman1_week17_source' -or $TargetDb -ne 'infoman1_week17_restore') {
    throw 'Refusing to run: unexpected database names.'
}

if (-not $MysqlExe) {
    $MysqlExe = 'C:\Program Files\MySQL\MySQL Server 9.7\bin\mysql.exe'
}
if (-not $DumpExe) {
    $DumpExe = 'C:\Program Files\MySQL\MySQL Server 9.7\bin\mysqldump.exe'
}
foreach ($exe in @($MysqlExe, $DumpExe)) {
    if (-not (Test-Path $exe)) { throw "Required MySQL tool not found: $exe" }
}

foreach ($name in 'MYSQL_ROOT_PASSWORD','WK17_RUNTIME_PASSWORD','WK17_REPORT_PASSWORD','WK17_BACKUP_PASSWORD','WK17_RESTORE_PASSWORD') {
    if (-not (Get-Item "Env:$name" -ErrorAction SilentlyContinue)) {
        throw "$name is not set."
    }
}

$releaseDir = Join-Path $PSScriptRoot 'release'
$evidenceDir = Join-Path $PSScriptRoot 'evidence\backup'
New-Item -ItemType Directory -Force -Path $evidenceDir | Out-Null

$rawDump = Join-Path $evidenceDir 'source_dump_raw.sql'
$saneDump = Join-Path $evidenceDir 'source_dump_sanitized.sql'

# ---------------------------------------------------------------------------
# 1. Create the empty target and provision the maintenance identities
# ---------------------------------------------------------------------------
$env:MYSQL_PWD = $env:MYSQL_ROOT_PASSWORD
"DROP DATABASE IF EXISTS $TargetDb; CREATE DATABASE $TargetDb CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;" |
    & $MysqlExe -h 127.0.0.1 -P 3307 -u root
if ($LASTEXITCODE -ne 0) { throw 'Could not create the empty restore target.' }

$maintenanceSql = Get-Content (Join-Path $releaseDir 'access_control_maintenance.sql') -Raw
$maintenanceSql = $maintenanceSql.Replace('<SOURCE_DB>', $SourceDb).
    Replace('<TARGET_DB>', $TargetDb).
    Replace('<BACKUP_PASSWORD>', $env:WK17_BACKUP_PASSWORD).
    Replace('<RESTORE_PASSWORD>', $env:WK17_RESTORE_PASSWORD)
$maintenanceSql | & $MysqlExe -h 127.0.0.1 -P 3307 -u root
if ($LASTEXITCODE -ne 0) { throw 'Could not provision the backup/restore identities.' }
Remove-Item Env:\MYSQL_PWD

# ---------------------------------------------------------------------------
# 2. Dump as the backup identity
# ---------------------------------------------------------------------------
$env:MYSQL_PWD = $env:WK17_BACKUP_PASSWORD
& $DumpExe -h 127.0.0.1 -P 3307 -u $BackupUser `
    --single-transaction --no-tablespaces --skip-add-drop-table --skip-add-locks `
    --skip-masking-policies --set-gtid-purged=OFF --no-create-db --skip-comments `
    $SourceDb department employee salary_changes auth_user |
    Set-Content -Path $rawDump -Encoding ASCII
if ($LASTEXITCODE -ne 0) { throw "mysqldump failed with exit code $LASTEXITCODE." }
Remove-Item Env:\MYSQL_PWD

# ---------------------------------------------------------------------------
# 3. Sanitize and inspect the dump
# ---------------------------------------------------------------------------
$dumpText = Get-Content $rawDump -Raw

# Views are not dumped at all (explicit table list), but a source-specific
# DEFINER could still appear on a trigger or routine. Strip any that exist so
# the dump restores under the restore account's own identity.
$dumpText = [regex]::Replace($dumpText, '(?m)^.*DEFINER=.*\r?\n', '')
# Defence in depth: these would let the dump rename or overwrite a database.
$dumpText = [regex]::Replace($dumpText, '(?im)^\s*CREATE\s+DATABASE\b.*\r?\n', '')
$dumpText = [regex]::Replace($dumpText, '(?im)^\s*USE\s+`?[^;]+;.*\r?\n', '')
Set-Content -Path $saneDump -Value $dumpText -Encoding ASCII

$problems = @()
if ($dumpText -match 'DEFINER=') { $problems += 'DEFINER clause survived sanitization' }
if ($dumpText -match '(?im)^\s*CREATE\s+DATABASE\b') { $problems += 'dump still creates a database' }
if ($dumpText -match '(?im)^\s*USE\s+') { $problems += 'dump still selects a database' }
if ($dumpText -match '(?im)^\s*DROP\s+TABLE\b') { $problems += 'dump still drops tables' }
if ($problems.Count -gt 0) { throw ('Unsafe dump: ' + ($problems -join '; ')) }

# ---------------------------------------------------------------------------
# 4. Restore as the restore identity, then install reviewed code objects
# ---------------------------------------------------------------------------
$env:MYSQL_PWD = $env:WK17_RESTORE_PASSWORD
Get-Content $saneDump -Raw | & $MysqlExe -h 127.0.0.1 -P 3307 -u $RestoreUser $TargetDb
if ($LASTEXITCODE -ne 0) { throw "Restore failed with exit code $LASTEXITCODE." }
Remove-Item Env:\MYSQL_PWD

$env:MYSQL_PWD = $env:MYSQL_ROOT_PASSWORD
Get-Content (Join-Path $releaseDir 'views.sql') -Raw |
    & $MysqlExe -h 127.0.0.1 -P 3307 -u root $TargetDb
if ($LASTEXITCODE -ne 0) { throw 'Installing the report view on the target failed.' }

# The dump cannot contain MySQL accounts or grants: provision them on the target
# from the same sanitized template used by the source install.
$grantSql = Get-Content (Join-Path $releaseDir 'access_control.sql') -Raw
$grantSql = $grantSql.Replace('<DB_NAME>', $TargetDb).
    Replace('<RUNTIME_USER>', $TargetRuntimeUser).
    Replace('<REPORT_USER>', $TargetReportUser).
    Replace('<RUNTIME_PASSWORD>', $env:WK17_RUNTIME_PASSWORD).
    Replace('<REPORT_PASSWORD>', $env:WK17_REPORT_PASSWORD)
$grantSql | & $MysqlExe -h 127.0.0.1 -P 3307 -u root
if ($LASTEXITCODE -ne 0) { throw 'Provisioning least-privilege accounts on the target failed.' }
Remove-Item Env:\MYSQL_PWD

# ---------------------------------------------------------------------------
# 5. Verify the restore
# ---------------------------------------------------------------------------
$env:MYSQL_PWD = $env:MYSQL_ROOT_PASSWORD
$checkSql = @"
SELECT
  (SELECT COUNT(*) FROM department)     AS departments,
  (SELECT COUNT(*) FROM employee)       AS employees,
  (SELECT COUNT(*) FROM salary_changes) AS ledger_rows,
  (SELECT ROUND(SUM(salary), 2) FROM employee) AS payroll;
SELECT id, emp_code, first_name, last_name, salary
  FROM employee WHERE emp_code IN ('E1001', 'W17A') ORDER BY id;
SELECT COUNT(*) AS view_rows, ROUND(SUM(drift), 2) AS drift
  FROM v_employee_salary;
"@
$restoreSummary = $checkSql | & $MysqlExe -h 127.0.0.1 -P 3307 -u root --table $TargetDb
Remove-Item Env:\MYSQL_PWD
$restoreSummary | Tee-Object -FilePath (Join-Path $evidenceDir 'restore_summary.txt')

$summaryText = ($restoreSummary -join "`n")
if ($summaryText -notmatch '6\s*\|\s*9\s*\|\s*13\s*\|\s*55321\.00') {
    throw 'Restored counts do not match the source after UAT (6 / 9 / 13 / 55321.00).'
}
if ($summaryText -notmatch '9\s*\|\s*0\.00') {
    throw 'Restored view does not report 9 rows with zero drift.'
}

Write-Output ''
Write-Output "Backup:  $rawDump"
Write-Output "Sanitized dump: $saneDump"
Write-Output "Restore target: $TargetDb"
Write-Output 'Next: provision application users on the target and point the app at it.'
