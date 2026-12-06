param([Parameter(Mandatory=$true)][string]$Stage,[switch]$WithGraph)
$ErrorActionPreference='Stop'
$repositoryRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$trainingRoot=[IO.Path]::GetFullPath($Stage)
$settings=Get-Content -LiteralPath "$trainingRoot\stack-private.json" -Raw|ConvertFrom-Json
if($settings.project -ne 'mes-training-20261130' -or $settings.database -ne 'mes_training'){throw 'Isolated training project required'}
foreach($file in 'stack.env','assistant-gateway.env','assistant-runtime.env','nginx-active.conf','frontend/index.html'){if(!(Test-Path -LiteralPath (Join-Path $trainingRoot $file))){throw "Training setup incomplete: $file"}}
$arguments=@('compose','--env-file',"$trainingRoot/stack.env",'-f',"$repositoryRoot/backend/deploy/training/compose.yaml",'--profile','apps','--profile','assistant')
if($WithGraph){if(!$settings.neo4jPassword -or $settings.neo4jPassword.Length -lt 32){throw 'Configure the dedicated graph first with prepare-graph.py'};$arguments+=@('--profile','graph')}
$arguments+=@('up','-d','--wait','--wait-timeout','180')
& docker @arguments
if($LASTEXITCODE -ne 0){throw 'Training service startup incomplete; inspect only this Compose project logs'}
'MES training: http://127.0.0.1:28090 ; original development ports were not changed.'
