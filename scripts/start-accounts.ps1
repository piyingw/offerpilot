param(
    [ValidateSet('local','smtp')][string]$MailMode = 'local',
    [string]$SenderEmail,
    [ValidateRange(1024,65535)][int]$Port = 18652,
    [ValidateRange(1024,65535)][int]$AgentPort = 18752,
    [string]$AgentPython = $env:CAREER_AGENT_PYTHON,
    [switch]$IsolatedTest
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$runtime = Join-Path $root '.account-runtime'
$browserHost = '127.0.0.1'
if ($IsolatedTest) {
    if ($MailMode -ne 'local') { throw 'Isolated tests must use local mail.' }
    $runtime = Join-Path $runtime 'm3-integration'
    if (-not $PSBoundParameters.ContainsKey('Port')) { $Port=18655 }
    if (-not $PSBoundParameters.ContainsKey('AgentPort')) { $AgentPort=18755 }
}
if ($MailMode -eq 'smtp') {
    if (-not $PSBoundParameters.ContainsKey('AgentPort')) { $AgentPort=18753 }
    if (-not $PSBoundParameters.ContainsKey('Port')) { $Port = 18653 }
    if (-not $SenderEmail) { $SenderEmail = $env:CAREER_SMTP_SENDER }
    $senderFile = Join-Path $root '.secrets/qq-smtp-sender.txt'
    if (-not $SenderEmail -and (Test-Path -LiteralPath $senderFile -PathType Leaf)) {
        $SenderEmail = (Get-Content -LiteralPath $senderFile -Raw -Encoding utf8).Trim()
    }
    if ($SenderEmail -notmatch '^[a-zA-Z0-9][a-zA-Z0-9._+-]{0,63}@qq\.com\z' -or $SenderEmail.Contains('..')) {
        throw 'Provide the QQ mailbox that issued the SMTP authorization code (-SenderEmail or .secrets/qq-smtp-sender.txt).'
    }
    $authFile = Join-Path $root '.secrets/qq-smtp-authorization.txt'
    if (-not (Test-Path -LiteralPath $authFile -PathType Leaf)) { throw 'Missing private QQ SMTP authorization file.' }
    $env:CAREER_SMTP_SENDER = $SenderEmail.Trim().ToLowerInvariant()
    $env:CAREER_SMTP_AUTH_FILE = $authFile
    $runtime = Join-Path $runtime 'smtp'
    $browserHost = 'localhost'
}
$site = Join-Path $runtime 'site'
New-Item -ItemType Directory -Path $site -Force | Out-Null
if ($MailMode -eq 'local') {
    $env:CAREER_MAILBOX_DIR = (New-Item -ItemType Directory -Path (Join-Path $runtime 'mailbox') -Force).FullName
} else {
    Remove-Item Env:CAREER_MAILBOX_DIR -ErrorAction SilentlyContinue
}
$env:VITE_ACCOUNT_MAIL_MODE = $MailMode
$env:CAREER_MAIL_MODE = $MailMode
$env:VITE_ACCOUNT_MODE = 'true'
$env:CAREER_ACCOUNT_MODE = 'true'
if (-not $env:CAREER_REVIEW_WORKER) { $env:CAREER_REVIEW_WORKER = 'true' }
$env:CAREER_AGENT_URL = "http://127.0.0.1:$AgentPort"
$env:CAREER_BACKEND_URL = "http://127.0.0.1:$Port"
$env:CAREER_AGENT_AUTH_FILE = Join-Path $runtime 'agent-token.txt'
$env:CAREER_REVIEW_DB = Join-Path $runtime 'review.sqlite'
$env:CAREER_DEMO_JOB_FILE = Join-Path $root 'samples/jobs-demo.csv'
if (-not $AgentPython) { $AgentPython = Join-Path $root '.venv/Scripts/python.exe' }
if (-not (Test-Path -LiteralPath $AgentPython -PathType Leaf) -and -not $PSBoundParameters.ContainsKey('AgentPython') -and -not $env:CAREER_AGENT_PYTHON) {
    $previous = Join-Path $root '.account-runtime/python-path.txt'
    if (Test-Path -LiteralPath $previous -PathType Leaf) { $AgentPython = (Get-Content -LiteralPath $previous -Raw).Trim() }
}
if (-not (Test-Path -LiteralPath $AgentPython -PathType Leaf)) { throw 'Install agent/requirements.txt in .venv or set CAREER_AGENT_PYTHON.' }
& $AgentPython -c 'import uvicorn, langgraph.checkpoint.sqlite'
if ($LASTEXITCODE) { throw 'Install agent/requirements.txt in the selected Python environment.' }
if ($PSBoundParameters.ContainsKey('AgentPython')) { [IO.File]::WriteAllText((Join-Path $root '.account-runtime/python-path.txt'),(Resolve-Path -LiteralPath $AgentPython).Path) }
& $AgentPython (Join-Path $root 'scripts/init_m2_agent_secret.py')
if ($LASTEXITCODE) { throw 'Could not initialize private Agent token.' }
$env:CAREER_PORT = "$Port"
$env:SERVER_ADDRESS = '127.0.0.1'
$env:CAREER_DB_URL = 'jdbc:h2:file:' + (Join-Path $runtime 'accounts').Replace('\','/') + ';MODE=MySQL;DATABASE_TO_LOWER=TRUE'
$env:CAREER_DB_USER = 'sa'
$env:CAREER_DB_PASSWORD = ''
$env:SPRING_DATASOURCE_DRIVER_CLASS_NAME = 'org.h2.Driver'
$env:SPRING_WEB_RESOURCES_STATIC_LOCATIONS = ([Uri]($site + [IO.Path]::DirectorySeparatorChar)).AbsoluteUri
Push-Location (Join-Path $root 'web')
try {
    if (-not (Test-Path -LiteralPath 'node_modules/vite')) { npm ci; if ($LASTEXITCODE) { exit $LASTEXITCODE } }
    npm run build -- --outDir "$site"
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
} finally { Pop-Location }
Write-Host "Account preview: http://${browserHost}:$Port/  (mail: $MailMode)"
if ($MailMode -eq 'local') { Write-Host 'Test inbox: run scripts/open-test-mailbox.cmd in a second window.' }
Push-Location (Join-Path $root 'backend')
try {
    $agent = Start-Process -FilePath $AgentPython -ArgumentList '-m','uvicorn','career_agent.main:app','--host','127.0.0.1','--port',"$AgentPort",'--no-access-log' -WorkingDirectory (Join-Path $root 'agent') -WindowStyle Hidden -PassThru
    $ready=$false
    for($attempt=0;$attempt -lt 45;$attempt++) {
        Start-Sleep -Milliseconds 400
        if ($agent.HasExited) { throw 'Agent exited on startup. Check the Python environment and port.' }
        try { $ready=(Invoke-RestMethod "$env:CAREER_AGENT_URL/health" -TimeoutSec 2).status -eq 'ok' } catch { $ready=$false }
        if ($ready) { break }
    }
    if (-not $ready -or $agent.HasExited) { throw 'Agent did not become ready.' }
    mvn '-Dspring-boot.run.useTestClasspath=true' spring-boot:run; exit $LASTEXITCODE
} finally { if ($agent -and -not $agent.HasExited) { $agent.Kill() }; Pop-Location }
