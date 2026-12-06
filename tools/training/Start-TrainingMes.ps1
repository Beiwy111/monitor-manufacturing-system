param(
    [Parameter(Mandatory=$true)][string]$Stage,
    [ValidateSet(28088,28089)][int]$Port=28088,
    [switch]$EnableCache,
    [switch]$EnableIntegration,
    [switch]$EnableReplica
)
$ErrorActionPreference='Stop'
$repositoryRoot=(Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$trainingRoot=[IO.Path]::GetFullPath($Stage)
if ($trainingRoot.StartsWith($repositoryRoot.TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase)) {throw 'Training runtime must stay outside the repository'}
$settings=Get-Content -LiteralPath "$trainingRoot\stack-private.json" -Raw | ConvertFrom-Json
if ($settings.project -ne 'mes-training-20261130' -or $settings.database -ne 'mes_training') {throw 'Isolated training stack required'}
if (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue) {throw 'Training HTTP port occupied'}
$classpath="$trainingRoot\checks\backend\classes;"+(Get-Content -LiteralPath "$trainingRoot\checks\dependencies.txt" -Raw).Trim()
$configuration=@{
    spring=@{datasource=@{url='jdbc:mysql://127.0.0.1:23306/mes_training?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true';username='mes_training_app';password=$settings.appPassword};data=@{redis=@{host='127.0.0.1';port=26380}}};
    auth=@{'jwt-secret'=$settings.jwtSecret};face=@{enabled=$false};deepseek_finance=@{enabled=$false};
    mes=@{face=@{enabled=$false};demo=@{enabled=$false};'instance-id'="mes-$Port";runtime=@{'persistence-enabled'=$true};training=@{enabled=$true;'service-secret'=$settings.serviceSecret;events=@{enabled=$true};notifications=@{enabled=$true;url='http://127.0.0.1:28094'};rabbit=@{host='127.0.0.1';port=25672;username=$settings.rabbitUser;password=$settings.rabbitPassword}}};
    mybatis=@{configuration=@{'log-impl'='org.apache.ibatis.logging.nologging.NoLoggingImpl'}}
}
$configuration.mes.training.cluster=@{enabled=$true};$configuration.mes.training.acceptance=@{enabled=$true}
$variables=@{SPRING_APPLICATION_JSON=($configuration|ConvertTo-Json -Depth 12 -Compress);MES_LOG_DIR="$trainingRoot\logs\mes-$Port";MES_SHARED_IMAGE_DIR="$trainingRoot\data\shared-images"}
if($EnableCache){$configuration.mes.training.cache=@{enabled=$true;host='127.0.0.1';port=21211};$variables.SPRING_APPLICATION_JSON=$configuration|ConvertTo-Json -Depth 12 -Compress}
if($EnableIntegration){$configuration.mes.training.integration=@{enabled=$true;'rmi-host'='127.0.0.1';'registry-port'=2199;'soap-url'='http://127.0.0.1:28095/soap'};$variables.SPRING_APPLICATION_JSON=$configuration|ConvertTo-Json -Depth 12 -Compress}
if($EnableReplica){$configuration.mes.training.datasource=@{enabled=$true;'replica-url'='jdbc:mysql://127.0.0.1:23307/mes_training?serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&connectTimeout=800&socketTimeout=1200';'replica-user'='mes_training_read';'replica-password'=$settings.readPassword};$variables.SPRING_APPLICATION_JSON=$configuration|ConvertTo-Json -Depth 12 -Compress}
$previous=@{}
try {
    foreach ($name in $variables.Keys){$previous[$name]=[Environment]::GetEnvironmentVariable($name,'Process');[Environment]::SetEnvironmentVariable($name,$variables[$name],'Process')}
    $stamp=Get-Date -Format 'yyyyMMdd-HHmmss'
    $arguments=@('-Xmx512m','-Duser.timezone=Asia/Shanghai','-cp',('"'+$classpath+'"'),'com.upc.computer.ComputerApplication',"--server.port=$Port",'--spring.profiles.active=training','--deepseek-finance.enabled=false')
    $process=Start-Process -FilePath (Get-Command java).Source -ArgumentList $arguments -WorkingDirectory $repositoryRoot -WindowStyle Hidden -RedirectStandardOutput "$trainingRoot\checks\mes-$Port-$stamp.log" -RedirectStandardError "$trainingRoot\checks\mes-$Port-$stamp.errors.log" -PassThru
    @{pid=$process.Id;port=$Port;log="$trainingRoot\checks\mes-$Port-$stamp.log";stage=$trainingRoot}|ConvertTo-Json|Set-Content -LiteralPath "$trainingRoot\checks\mes-$Port-process.json"
    "Training MES PID=$($process.Id) HTTP=$Port; isolated Docker database and Redis"
} finally {foreach ($name in $variables.Keys){[Environment]::SetEnvironmentVariable($name,$previous[$name],'Process')}}
