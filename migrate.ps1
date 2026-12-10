param([switch]$AdoptExisting, [string]$DatabaseName='participant_privacy')
# Explicit schema operation. Back up the existing app database before adoption.
$previous = @{}
foreach ($name in @('DB_PASSWORD','MIGRATION_DATABASE')) { $previous[$name] = [Environment]::GetEnvironmentVariable($name,'Process') }
try {
    if ([string]::IsNullOrEmpty($env:DB_PASSWORD)) {
        $password = Read-Host 'Application database password' -AsSecureString
        $env:DB_PASSWORD = [System.Management.Automation.PSCredential]::new('app',$password).GetNetworkCredential().Password
    }
    $env:MIGRATION_DATABASE = $DatabaseName
    $arguments = '--migrate-database'
    if ($AdoptExisting) { $arguments += ' --adopt-existing' }
    & "$PSScriptRoot\mvnw.cmd" -f "$PSScriptRoot\pom.xml" spring-boot:run "-Dspring-boot.run.arguments=$arguments" '-Dspring-boot.run.jvmArguments=-Dspring.devtools.restart.enabled=false'
    if ($LASTEXITCODE -ne 0) { throw 'Migration failed. Do not reset history; review the error and migration guide.' }
} finally {
    foreach ($name in $previous.Keys) { [Environment]::SetEnvironmentVariable($name,$previous[$name],'Process') }
}
