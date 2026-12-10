param([string]$PostgresBin='C:/Program Files/PostgreSQL/18/bin',[string]$MavenCommand="$PSScriptRoot/mvnw.cmd")
$ErrorActionPreference='Stop'
# A new cluster and random port; never connects to the user's PostgreSQL server.
$testRoot=Join-Path $PSScriptRoot ('work/pg-test-'+[guid]::NewGuid().ToString('N'))
$testData=Join-Path $testRoot 'data'
New-Item -ItemType Directory -Path $testRoot | Out-Null
$listener=[System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback,0)
$listener.Start();$testPort=$listener.LocalEndpoint.Port;$listener.Stop()
$previousUrl=$env:PP_TEST_URL;$started=$false
try {
    & "$PostgresBin/initdb.exe" -D $testData -U postgres -A trust --encoding=UTF8 --locale=C *> (Join-Path $testRoot 'init.log')
    if ($LASTEXITCODE -ne 0) { throw "Temporary cluster initialisation failed. See $testRoot/init.log" }
    Add-Content (Join-Path $testData 'postgresql.conf') "`nlisten_addresses='127.0.0.1'`nport=$testPort`ncluster_name='participant-privacy-isolated-test'"
    # Wait for pg_ctl itself, not its long-running server descendant (Windows).
    $serverLog=Join-Path $testRoot 'server.log'
    $startProcess=Start-Process -FilePath "$PostgresBin/pg_ctl.exe" -ArgumentList @('-D', ('"'+$testData+'"'), '-l', ('"'+$serverLog+'"'), '-w', 'start') -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $testRoot 'start.log') -RedirectStandardError (Join-Path $testRoot 'start-error.log')
    $startProcess.WaitForExit()
    if ($startProcess.ExitCode -ne 0) { throw 'Temporary cluster start failed.' }
    $started=$true
    & "$PostgresBin/createdb.exe" -h 127.0.0.1 -p $testPort -U postgres pp_test
    if ($LASTEXITCODE -ne 0) { throw 'Temporary database creation failed.' }
    $env:PP_TEST_URL="jdbc:postgresql://127.0.0.1:$testPort/pp_test"
    & $MavenCommand -f "$PSScriptRoot/pom.xml" '-Dtest=PostgresMigrationTests,PostgresReleaseWorkflowTests' test
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL tests failed.' }
} finally {
    $env:PP_TEST_URL=$previousUrl
    if ($started) { & "$PostgresBin/pg_ctl.exe" -D $testData -m fast -w stop }
    Write-Host "Isolated test cluster stopped. Diagnostic files retained at $testRoot"
}
