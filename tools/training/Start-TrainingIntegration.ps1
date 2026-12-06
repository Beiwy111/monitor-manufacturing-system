param([Parameter(Mandatory=$true)][string]$Stage)
$ErrorActionPreference='Stop'
$trainingRoot=[IO.Path]::GetFullPath($Stage)
$settings=Get-Content -LiteralPath "$trainingRoot\stack-private.json" -Raw|ConvertFrom-Json
if($settings.project -ne 'mes-training-20261130' -or $settings.database -ne 'mes_training'){throw 'Isolated training stack required'}
foreach($trainingPort in 28095,2199,2200){if(Get-NetTCPConnection -LocalPort $trainingPort -State Listen -ErrorAction SilentlyContinue){throw 'Integration test port occupied'}}
$variables=@{
    INTEGRATION_JDBC_URL='jdbc:mysql://127.0.0.1:23306/mes_training?serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true';
    INTEGRATION_DB_USER='mes_training_read';INTEGRATION_DB_PASSWORD=$settings.readPassword;MES_SERVICE_SECRET=$settings.serviceSecret;MES_LOG_DIR="$trainingRoot\logs\integration"
}
$previous=@{}
try{
    foreach($name in $variables.Keys){$previous[$name]=[Environment]::GetEnvironmentVariable($name,'Process');[Environment]::SetEnvironmentVariable($name,$variables[$name],'Process')}
    $stamp=Get-Date -Format 'yyyyMMdd-HHmmss'
    $process=Start-Process -FilePath (Get-Command java).Source -ArgumentList @('-Xmx256m','-Duser.timezone=Asia/Shanghai','-jar',('"'+$trainingRoot+'\integration\integration-service-1.0.0.jar"'),'--server.port=28095') -WorkingDirectory $trainingRoot -WindowStyle Hidden -RedirectStandardOutput "$trainingRoot\checks\integration-$stamp.log" -RedirectStandardError "$trainingRoot\checks\integration-$stamp.errors.log" -PassThru
    @{pid=$process.Id;port=28095;stage=$trainingRoot;log="$trainingRoot\checks\integration-$stamp.log"}|ConvertTo-Json|Set-Content -LiteralPath "$trainingRoot\checks\integration-process.json"
    "Training integration JVM PID=$($process.Id), SOAP=28095 RMI=2199/2200, read-only training DB"
}finally{foreach($name in $variables.Keys){[Environment]::SetEnvironmentVariable($name,$previous[$name],'Process')}}
