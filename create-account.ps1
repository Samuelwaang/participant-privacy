param([switch]$ResetPassword, [switch]$Admin)
# Local administrator command. Does not open a web server or generate a population release.
$names = @('DB_PASSWORD', 'PROVISION_USERNAME', 'PROVISION_PARTICIPANT_ID', 'PROVISION_TEMP_PASSWORD', 'PROVISION_RESET', 'PROVISION_ADMIN')
$previous = @{}
foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
try {
    if ([string]::IsNullOrEmpty($env:DB_PASSWORD)) {
        $databasePassword = Read-Host 'Database password for participant_app' -AsSecureString
        $env:DB_PASSWORD = [System.Management.Automation.PSCredential]::new('participant_app', $databasePassword).GetNetworkCredential().Password
    }
    $env:PROVISION_USERNAME = Read-Host 'Login username (e.g. participant003)'
    $env:PROVISION_ADMIN = $Admin.IsPresent.ToString().ToLowerInvariant()
    $env:PROVISION_RESET = $ResetPassword.IsPresent.ToString().ToLowerInvariant()
    if (!$ResetPassword -and !$Admin) { $env:PROVISION_PARTICIPANT_ID = Read-Host 'Existing source participant ID (e.g. demo-003)' }
    $temporary = Read-Host 'Temporary password (at least 12 characters; expires in 24 hours)' -AsSecureString
    $confirm = Read-Host 'Confirm temporary password' -AsSecureString
    $env:PROVISION_TEMP_PASSWORD = [System.Management.Automation.PSCredential]::new('temporary', $temporary).GetNetworkCredential().Password
    $confirmed = [System.Management.Automation.PSCredential]::new('temporary', $confirm).GetNetworkCredential().Password
    if ($env:PROVISION_TEMP_PASSWORD -cne $confirmed) { throw 'Passwords do not match.' }
    & "$PSScriptRoot\mvnw.cmd" -f "$PSScriptRoot\pom.xml" spring-boot:run '-Dspring-boot.run.arguments=--provision-account' '-Dspring-boot.run.jvmArguments=-Dspring.devtools.restart.enabled=false'
    if ($LASTEXITCODE -ne 0) { throw 'Account creation failed. Review the error above; no password is printed.' }
} finally {
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process') }
    $confirmed = $null
}
