param([Parameter(Mandatory=$true)][string]$Stage)
$ErrorActionPreference='Stop'
$repositoryRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$trainingRoot=[IO.Path]::GetFullPath($Stage)
if($trainingRoot.StartsWith($repositoryRoot.TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase)){throw 'External training directory required'}
$settings=Get-Content -LiteralPath "$trainingRoot\stack-private.json" -Raw|ConvertFrom-Json
if($settings.project -ne 'mes-training-20261130'){throw 'Isolated training project required'}
$graphEnabled=@(Get-Content -LiteralPath "$trainingRoot\stack.env") -contains 'TRAINING_GRAPH_ENABLED=true'
[void][IO.Directory]::CreateDirectory((Join-Path $trainingRoot 'checks'))
Push-Location $repositoryRoot
try{
    foreach($module in 'integration-contracts','notification-service','integration-service'){
        $output=@{'integration-contracts'='contracts';'notification-service'='notification';'integration-service'='integration'}[$module]
        $goal=if($module -eq 'integration-contracts'){'install'}else{'package'}
        mvn -f "backend/services/$module/pom.xml" "-Dtraining.output=$trainingRoot/$output" '-Dmaven.jar.forceCreation=true' $goal *> "$trainingRoot/checks/build-$module.log"
        if($LASTEXITCODE -ne 0){throw "Module build failed: $module; inspect external checks/build-$module.log"}
    }
    python tools/training/prepare-build.py --stage $trainingRoot
    if($LASTEXITCODE -ne 0){throw 'External build setup failed'}
    mvn -f "$trainingRoot/checks/pom.xml" -Pquality '-Dtest=*,!ComputerApplicationTests' test *> "$trainingRoot/checks/build-main-tests.log"
    if($LASTEXITCODE -ne 0){throw 'Main regression failed; inspect external checks/build-main-tests.log'}
    python tools/training/prepare-deployment.py --stage $trainingRoot
    if($LASTEXITCODE -ne 0){throw 'Public deployment resources failed'}
    mvn -f "$trainingRoot/deployment/pom.xml" -DskipTests '-Dmaven.jar.forceCreation=true' package *> "$trainingRoot/checks/build-deployment.log"
    if($LASTEXITCODE -ne 0){throw 'Deployment package failed'}
    $frontendTests=@(rg --files frontend/src frontend/tests | Where-Object {$_ -match '\.test\.(js|mjs)$'})
    node --test $frontendTests *> "$trainingRoot/checks/build-frontend-tests.log"
    if($LASTEXITCODE -ne 0){throw 'Frontend regression failed'}
    python -m unittest discover -s tools/training/tests -p 'test_artifact_contracts.py' *> "$trainingRoot/checks/build-artifact-tests.log"
    if($LASTEXITCODE -ne 0){throw 'Artifact contract verification regression failed'}
    $previous=@{}
    try{
        foreach($name in 'VITE_TRAINING_INTEGRATION','VITE_TRAINING_REALTIME','VITE_TRAINING_POI','VITE_TRAINING_GRAPH'){$previous[$name]=[Environment]::GetEnvironmentVariable($name,'Process');[Environment]::SetEnvironmentVariable($name,$(if($name -eq 'VITE_TRAINING_GRAPH' -and !$graphEnabled){'false'}else{'true'}),'Process')}
        Push-Location frontend
        try{npx vite build --outDir "$trainingRoot/frontend" *> "$trainingRoot/checks/build-frontend.log";if($LASTEXITCODE -ne 0){throw 'Frontend build failed'}}finally{Pop-Location}
    }finally{foreach($name in $previous.Keys){[Environment]::SetEnvironmentVariable($name,$previous[$name],'Process')}}
    python tools/training/build-deployment.py --stage $trainingRoot
    if($LASTEXITCODE -ne 0){throw 'Image build or private-resource check failed'}
    'Training images and frontend built; original target/helper builds preserved. Start separately with Start-TrainingStack.ps1.'
}finally{Pop-Location}
