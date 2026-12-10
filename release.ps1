param(
    [Parameter(Mandatory=$true)]
    [ValidateSet('diagnose','initialise-policy','adopt-legacy','generate','publish','status')]
    [string]$Action,
    [long]$ReleaseId
)
# Trusted local administrator operation. No HTTP administration endpoint is exposed.
$names = @('DB_PASSWORD','RELEASE_ACTION','RELEASE_ID','RELEASE_ACTOR')
$previous = @{}
foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
try {
    if ($Action -eq 'publish' -and $ReleaseId -le 0) { throw 'Supply -ReleaseId with the ID printed by generate/status.' }
    if ([string]::IsNullOrEmpty($env:DB_PASSWORD)) {
        $password = Read-Host 'Database password for participant_app' -AsSecureString
        $env:DB_PASSWORD = [System.Management.Automation.PSCredential]::new('participant_app', $password).GetNetworkCredential().Password
    }
    $env:RELEASE_ACTION = $Action
    $env:RELEASE_ID = $ReleaseId.ToString()
    if ($Action -notin @('status','diagnose')) { $env:RELEASE_ACTOR = Read-Host 'Operator name for the demo audit record' }
    $commandArgument = if ($Action -eq 'diagnose') { '--diagnose' } else { '--release-command' }
    & "$PSScriptRoot\mvnw.cmd" -f "$PSScriptRoot\pom.xml" spring-boot:run "-Dspring-boot.run.arguments=$commandArgument" '-Dspring-boot.run.jvmArguments=-Dspring.devtools.restart.enabled=false'
    if ($LASTEXITCODE -ne 0) { throw 'Release command failed. Review the error above.' }
} finally {
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process') }
}
