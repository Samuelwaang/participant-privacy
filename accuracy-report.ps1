param([string]$MavenCommand="$PSScriptRoot/mvnw.cmd")
# Offline test-only simulation. Does not start Spring or connect to any database.
& $MavenCommand -f "$PSScriptRoot/pom.xml" '-Dtest=SyntheticAccuracyReportTests' '-Daccuracy.report=true' test
if ($LASTEXITCODE -ne 0) { throw 'Accuracy report failed.' }
Write-Host "Report: $PSScriptRoot/reports/synthetic-accuracy/REPORT.md"
