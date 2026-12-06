# Exercise the real launcher with a fake Docker boundary; never start containers.
$ErrorActionPreference = 'Stop'
$repository = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..\..'))
$fixture = Join-Path $repository ('frontend\node_modules\.cache\mes\compreface-startup-' + [guid]::NewGuid().ToString('N'))
$module = Join-Path $fixture 'face\compreface'
New-Item -ItemType Directory -Path $module -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $PSScriptRoot '..\Start-CompreFace.ps1') -Destination (Join-Path $module 'Start-CompreFace.ps1')
'postgres_password=test-only' | Set-Content -LiteralPath (Join-Path $module '.env')
$global:MesStartupTestUpCalls = 0
$global:MesStartupTestVolume = 'compreface_120_postgres-data'

function docker {
    $arguments = @($args)
    $global:LASTEXITCODE = 0
    $command = $arguments -join ' '
    if ($arguments[0] -eq 'compose') {
        if ($arguments -contains 'config') {
            return (@{
                volumes = @{ 'postgres-data' = @{ name = 'compreface_120_postgres-data'; external = $true } }
                services = @{
                    'compreface-postgres-db' = @{
                        container_name = 'compreface-postgres-db'
                        environment = @{ POSTGRES_DB = 'test'; POSTGRES_USER = 'test'; POSTGRES_PASSWORD = 'test-only' }
                        volumes = @(@{ target = '/var/lib/postgresql/data'; type = 'volume'; source = 'postgres-data' })
                    }
                    'compreface-api' = @{ environment = @{ SAVE_IMAGES_TO_DB = 'false' } }
                }
            } | ConvertTo-Json -Depth 8 -Compress)
        }
        if ($arguments -contains 'up') { $global:MesStartupTestUpCalls++; return }
    }
    if ($command -like 'inspect *Config.Labels*') {
        return (@{ 'com.docker.compose.project.working_dir' = $global:MesStartupTestOwner
            'com.docker.compose.project' = 'compreface_120'
            'com.docker.compose.service' = 'compreface-postgres-db' } | ConvertTo-Json -Compress)
    }
    if ($command -like 'inspect *Mounts*') {
        return ConvertTo-Json -InputObject @(@{ Destination = '/var/lib/postgresql/data'; Type = 'volume'; Name = $global:MesStartupTestVolume }) -Compress
    }
    if ($command -like 'inspect *Config.Env*') {
        return '["POSTGRES_DB=test","POSTGRES_USER=test","POSTGRES_PASSWORD=test-only"]'
    }
    if ($arguments[0] -eq 'ps') {
        if ($command -like '*label=com.docker.compose.service=compreface-postgres-db*') { return 'db-id' }
        if ($arguments -contains '-a') { return 'compreface-postgres-db' }
        return # A stopped deployment, so it must not be mistaken for another checkout.
    }
    if ($arguments[0] -eq 'volume') { return 'compreface_120_postgres-data' }
    throw "Unexpected Docker operation: $command"
}

foreach ($ownerPath in @($module, (Join-Path $fixture 'compreface'))) {
    $global:MesStartupTestOwner = $ownerPath
    $global:MesStartupTestUpCalls = 0
    & (Join-Path $module 'Start-CompreFace.ps1')
    if ($global:MesStartupTestUpCalls -ne 1) { throw 'The current or migrated deployment did not reach compose up.' }
}

$global:MesStartupTestOwner = Join-Path $fixture 'another-checkout\compreface'
$global:MesStartupTestUpCalls = 0
$refused = $false
try { & (Join-Path $module 'Start-CompreFace.ps1') }
catch { $refused = $_.Exception.Message -like '*owning directory*' }
if (-not $refused -or $global:MesStartupTestUpCalls -ne 0) { throw 'A foreign stopped deployment must not be taken over.' }

$global:MesStartupTestOwner = Join-Path $fixture 'compreface'
$global:MesStartupTestVolume = 'wrong-volume'
$global:MesStartupTestUpCalls = 0
$refused = $false
try { & (Join-Path $module 'Start-CompreFace.ps1') }
catch { $refused = $_.Exception.Message -like '*data mount*' }
if (-not $refused -or $global:MesStartupTestUpCalls -ne 0) { throw 'A migrated deployment with the wrong data volume must be refused.' }
Write-Host '4 startup cases passed: current, migrated, foreign owner, wrong volume.'
