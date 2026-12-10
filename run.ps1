# Credentials stay in this process environment, not in the source files.
$previousPassword = [Environment]::GetEnvironmentVariable('DB_PASSWORD', 'Process')
try {
    if ([string]::IsNullOrEmpty($env:DB_PASSWORD)) {
        $securePassword = Read-Host 'Password for the participant_app database user' -AsSecureString
        $credential = [System.Management.Automation.PSCredential]::new('participant_app', $securePassword)
        $env:DB_PASSWORD = $credential.GetNetworkCredential().Password
    }
    & "$PSScriptRoot\mvnw.cmd" -f "$PSScriptRoot\pom.xml" spring-boot:run "-Dspring-boot.run.profiles=source-demo"
} finally {
    [Environment]::SetEnvironmentVariable('DB_PASSWORD', $previousPassword, 'Process')
}

