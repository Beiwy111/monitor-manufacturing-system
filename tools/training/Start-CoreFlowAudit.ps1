param(
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    [Parameter(Mandatory=$true)][string]$RunDirectory,
    [Parameter(Mandatory=$true)][string]$DependencyClasspathFile,
    [switch]$EnablePersistence
)
$ErrorActionPreference='Stop'
$repositoryRoot=(Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$auditRoot=[IO.Path]::GetFullPath($RunDirectory)
if ($auditRoot.StartsWith($repositoryRoot.TrimEnd('\')+'\',[StringComparison]::OrdinalIgnoreCase)) {throw 'Audit output must stay outside the project and live build directories'}
$config=Get-Content -LiteralPath $ConfigPath -Raw | ConvertFrom-Json
if ($config.database -notmatch '^mes_core_audit_\d{6}$' -or $config.username -notlike 'mes_core_*' -or $config.httpPort -ne 28088 -or $config.redisPort -ne 26379) {throw 'Isolated audit configuration required'}
if (Get-NetTCPConnection -LocalPort 28088 -State Listen -ErrorAction SilentlyContinue) {throw 'Audit HTTP port occupied'}
if (!(Test-Path -LiteralPath "$auditRoot\backend\classes\com\upc\computer\ComputerApplication.class")) {throw 'Build the external audit Maven project first'}
$dependencies=(Get-Content -LiteralPath $DependencyClasspathFile -Raw).Trim()
$classpath="$auditRoot\bootstrap;$auditRoot\backend\classes;$dependencies"
New-Item -ItemType Directory -Path "$auditRoot\bootstrap" -Force | Out-Null
& javac -encoding UTF-8 -cp $classpath -d "$auditRoot\bootstrap" "$PSScriptRoot\CoreFlowAuditMain.java"
if ($LASTEXITCODE -ne 0) {throw 'Audit bootstrap compile failed'}
$variables=@{
    SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:3306/$($config.database)?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai";
    SPRING_DATASOURCE_USERNAME=$config.username; SPRING_DATASOURCE_PASSWORD=$config.password;
    SPRING_DATA_REDIS_HOST='127.0.0.1'; SPRING_DATA_REDIS_PORT='26379'; MES_JWT_SECRET=$config.jwtSecret
}
$previous=@{}
try {
    foreach ($key in $variables.Keys) {$previous[$key]=[Environment]::GetEnvironmentVariable($key,'Process'); [Environment]::SetEnvironmentVariable($key,$variables[$key],'Process')}
    $auditArguments=@('-Xmx768m','-cp',('"'+$classpath+'"'),'CoreFlowAuditMain','--server.port=28088','--spring.profiles.active=core-audit','--deepseek-finance.enabled=false','--mes.demo.enabled=false','--logging.level.org.springframework.jdbc.core.JdbcTemplate=DEBUG')
    if ($EnablePersistence) {$auditArguments+='--mes.runtime.persistence-enabled=true'}
    $proc=Start-Process -FilePath (Get-Command java).Source -ArgumentList $auditArguments -WorkingDirectory "$repositoryRoot\backend" -WindowStyle Hidden -RedirectStandardOutput "$auditRoot\app.log" -RedirectStandardError "$auditRoot\app-errors.log" -PassThru
    $proc.Id | Set-Content -LiteralPath "$auditRoot\app-process.pid"
    "Audit JVM PID=$($proc.Id) port=28088; logs in $auditRoot"
} finally {
    foreach ($key in $variables.Keys) {[Environment]::SetEnvironmentVariable($key,$previous[$key],'Process')}
}
