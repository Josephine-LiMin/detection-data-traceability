# Windows PowerShell 5.1. 本脚本不按进程名结束进程。
param([Parameter(Mandatory)][ValidateSet('start','stop','update')][string]$Action, [switch]$NoBrowser)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$root = Split-Path $PSScriptRoot -Parent
Set-Location -LiteralPath $root
$state = Join-Path $root 'local\launcher'
$jar = Join-Path $root 'target\trace-1.jar'
$modelScript = Join-Path $root 'model\server.py'
$ports = @{java=8080; bge=8765}
$homepage = 'http://127.0.0.1:8080/'
$weights = Join-Path $root 'models\bge-small-zh-v1.5'

function Test-Endpoint([string]$kind) {
    try {
        if ($kind -eq 'java') {
            $data = Invoke-RestMethod -UseBasicParsing -Uri ($homepage+'api/info') -TimeoutSec 3
            return ($data.demo -eq $true -and $data.fields.Count -eq 12 -and $data.fields[0].id -eq 'report_no' -and $null -ne $data.batches)
        }
        $data = Invoke-RestMethod -UseBasicParsing -Uri 'http://127.0.0.1:8765/health' -TimeoutSec 4
        return ($data.ok -eq $true -and $data.reason -match 'BGE-small-zh-v1.5' -and $data.revision)
    } catch { return $false }
}

function Test-Listening([string]$kind) {
    $client = New-Object System.Net.Sockets.TcpClient
    try { $client.Connect('127.0.0.1',$ports[$kind]); return $true }
    catch { return $false }
    finally { $client.Dispose() }
}

function Get-JavaCandidates {
    # 允许单独指定解压安装的 JDK，无需修改 Windows 全局设置。
    $override = Join-Path $root 'local\java-home.txt'
    if (Test-Path -LiteralPath $override -PathType Leaf) {
        Get-Content -LiteralPath $override -Encoding UTF8 -TotalCount 1
    }
    $env:JAVA_HOME
    $env:JAVA_HOME_21_X64
    Get-Command java.exe -All -CommandType Application -ErrorAction SilentlyContinue |
        ForEach-Object { $_.Source }

    foreach ($base in @($env:ProgramFiles, $env:LOCALAPPDATA)) {
        if (!$base) { continue }
        foreach ($vendor in @('Java','Eclipse Adoptium','Microsoft','Amazon Corretto','Zulu','BellSoft','Semeru','Programs\Eclipse Adoptium','Programs\Java')) {
            Get-ChildItem -LiteralPath (Join-Path $base $vendor) -Directory -Filter '*21*' -ErrorAction SilentlyContinue |
                ForEach-Object { $_.FullName }
        }
    }
    if ($env:USERPROFILE) {
        Get-ChildItem -LiteralPath (Join-Path $env:USERPROFILE '.jdks') -Directory -Filter '*21*' -ErrorAction SilentlyContinue |
            ForEach-Object { $_.FullName }
    }
}

function Read-JavaProperties([string]$exe) {
    # Java 把版本和属性写到标准错误流，不能依赖厂商名称、语言或第一行。
    $proc = New-Object System.Diagnostics.Process
    $proc.StartInfo.FileName = $exe
    $proc.StartInfo.Arguments = '-XshowSettings:properties -version'
    $proc.StartInfo.UseShellExecute = $false
    $proc.StartInfo.CreateNoWindow = $true
    $proc.StartInfo.RedirectStandardError = $true
    $proc.StartInfo.RedirectStandardOutput = $true
    try {
        [void]$proc.Start()
        $stderr = $proc.StandardError.ReadToEndAsync()
        $stdout = $proc.StandardOutput.ReadToEndAsync()
        if (!$proc.WaitForExit(10000)) {
            $proc.Kill() # 仅本次新建的版本查询进程
            throw '版本查询超时'
        }
        if ($proc.ExitCode -ne 0) { throw "版本查询退出码 $($proc.ExitCode)" }
        $output = $stderr.Result + "`n" + $stdout.Result
        if ($output -notmatch '(?m)^\s*java\.specification\.version\s*=\s*([0-9.]+)\s*$') {
            throw '无法读取 Java 规范版本'
        }
        $major = $Matches[1]
        $runtime = if ($output -match '(?m)^\s*java\.home\s*=\s*(.+)$') { $Matches[1].Trim() }
        return @{version=$major;runtime=$runtime}
    } finally { $proc.Dispose() }
}

function Get-Java21 {
    $seen = @{}
    $needsJdk = $Action -eq 'update' -and !(Test-Path -LiteralPath (Join-Path $root 'incoming\trace-1.jar'))
    foreach ($value in (Get-JavaCandidates)) {
        if (!$value) { continue }
        try {
            $path = $value.Trim().Trim('"').TrimEnd('\','/')
            if (![IO.Path]::IsPathRooted($path)) { continue }
            if ($path -match '[\\/]java\.exe$') { $bin = $path }
            elseif ($path -match '[\\/]bin$') { $bin = Join-Path $path 'java.exe' }
            else { $bin = Join-Path $path 'bin\java.exe' }
            if ($seen[$bin]) { continue }
            $seen[$bin] = $true
            if (!(Test-Path -LiteralPath $bin -PathType Leaf)) {
                Write-Host "没有找到 $bin，继续查找。"
                continue
            }
            $probe = Read-JavaProperties $bin
            if ($probe.version -ne '21') {
                Write-Host "跳过 Java $($probe.version)  $bin"
                continue
            }
            $jdk = Split-Path (Split-Path $bin)
            # Oracle javapath 等重定向程序的真实安装目录由 JVM 报告。
            if ($probe.runtime -and (Test-Path -LiteralPath (Join-Path $probe.runtime 'bin\java.exe') -PathType Leaf)) {
                $jdk = $probe.runtime
                $bin = Join-Path $jdk 'bin\java.exe'
            }
            if ($needsJdk -and !(Test-Path -LiteralPath (Join-Path $jdk 'bin\javac.exe') -PathType Leaf)) {
                Write-Host "只有运行环境，构建需要 JDK 21，跳过 $bin"
                continue
            }
            $env:JAVA_HOME = $jdk
            Write-Host "使用 Java 21  $bin"
            return $bin
        } catch {
            Write-Host "无法检查 $value，$($_.Exception.Message)"
        }
    }
    throw '未检测到可用的 JDK 21。请将 JDK 21 根目录（包含 bin 的目录）写入项目 local\java-home.txt，保存为 UTF-8 后重试。'
}

function Get-ModelPython {
    foreach ($base in @($root,$env:USERPROFILE)) {
        $exe = Join-Path $base '.venv\Scripts\python.exe'
        if (Test-Path -LiteralPath $exe) {
            & $exe -c "import sys,importlib.util as u;sys.exit(0 if all(u.find_spec(m) for m in ('torch','sentence_transformers','transformers')) else 1)"
            if ($LASTEXITCODE -eq 0) { return $exe }
        }
    }
}

function Get-OwnedProcess([string]$kind) {
    $file = Join-Path $state "$kind.json"
    if (!(Test-Path -LiteralPath $file)) { return }
    $record = Get-Content -LiteralPath $file -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($record.root -ne $root -or $record.token -notmatch '^[a-f0-9]{32}$') { return }
    $proc = Get-CimInstance Win32_Process -Filter ("ProcessId=" + [int]$record.processId)
    if (!$proc -or $proc.CreationDate.ToUniversalTime().Ticks.ToString() -ne $record.created) { return }
    $marker = if ($kind -eq 'java') { '-Dtrace.launch=' } else { 'trace_launch=' }
    $entry = if ($kind -eq 'java') { $jar } else { $modelScript }
    if ($proc.CommandLine -and $proc.CommandLine.Contains($marker+$record.token) -and $proc.CommandLine.Contains($entry)) {
        return $record
    }
}

function Stop-Owned([string]$kind) {
    $record = Get-OwnedProcess $kind
    if (!$record) { Write-Host "$kind 没有可确认的本项目进程，跳过。"; return }
    # 只有持有同一随机标识、从本目录启动的服务才会处理退出请求。
    [IO.File]::WriteAllText((Join-Path $state ($record.token+'.stop')), '')
    for ($n=0; $n -lt 90; $n++) {
        Start-Sleep -Milliseconds 500
        if (!(Get-OwnedProcess $kind)) {
            Write-Host "$kind 已正常退出。"
            return
        }
    }
    throw "$kind 正在处理请求或尚未正常退出，请稍后重试。未强制终止任何程序。"
}

function Start-Managed([string]$kind,[string]$exe) {
    if (Test-Endpoint $kind) { Write-Host "$kind 服务已就绪，继续使用。"; return }
    $existing = Get-OwnedProcess $kind
    if (!$existing) {
        if (Test-Listening $kind) { throw "端口 $($ports[$kind]) 已占用，未确认服务身份，请检查原窗口。" }
        $token = [guid]::NewGuid().ToString('N')
        if ($kind -eq 'java') {
            if (!(Test-Path -LiteralPath $jar)) { throw '未找到 target\trace-1.jar，请先运行 update-demo.bat 或解压完整运行包。' }
            $arguments = "-Dtrace.launch=$token -jar `"$jar`" --spring.profiles.active=demo --server.port=8080"
        } else {
            $arguments = "-X trace_launch=$token -u `"$modelScript`""
        }
        Write-Host "正在启动 $kind，等待初始化…"
        $child = Start-Process -FilePath $exe -ArgumentList $arguments -WorkingDirectory $root -WindowStyle Hidden -PassThru -RedirectStandardOutput "$state\$kind.log" -RedirectStandardError "$state\$kind.err.log"
        $proc = Get-CimInstance Win32_Process -Filter "ProcessId=$($child.Id)"
        if (!$proc) { throw "$kind 启动失败，请查看 local\launcher 下的日志。" }
        @{root=$root;token=$token;processId=$child.Id;created=$proc.CreationDate.ToUniversalTime().Ticks.ToString()} |
            ConvertTo-Json | Set-Content -LiteralPath "$state\$kind.json" -Encoding UTF8
    }
    $limit = (Get-Date).AddSeconds(120)
    while ((Get-Date) -lt $limit) {
        if (!(Get-OwnedProcess $kind)) { throw "$kind 启动退出或身份无法核验，请查看 local\launcher 下的日志。" }
        if (Test-Endpoint $kind) { Write-Host "$kind 已就绪。"; return }
        Start-Sleep -Milliseconds 800
    }
    throw "$kind 初始化超时，请检查 local\launcher 日志与端口。"
}

function Start-Model {
    if (Test-Endpoint 'bge') { Write-Host 'BGE 已在线，保留当前模型服务。'; return }
    if (!(Test-Path -LiteralPath "$weights\revision.txt") -or
        !((Test-Path -LiteralPath "$weights\model.safetensors") -or (Test-Path -LiteralPath "$weights\pytorch_model.bin"))) {
        Write-Warning "本地权重或 revision.txt 不完整，检查 $weights。仍可使用字典和 Dice。"
        return
    }
    $python = Get-ModelPython
    if (!$python) { Write-Warning '项目及用户 .venv 中均未找到可用的 Python 模型环境，继续使用基础功能。'; return }
    Start-Managed 'bge' $python
}

function Build-Source {
    if (!$env:JAVA_HOME -or !(Test-Path -LiteralPath "$env:JAVA_HOME\bin\javac.exe")) { throw '源码构建需要 JAVA_HOME 指向完整 JDK 21。' }
    $mvn = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
    if (!$mvn) { throw '未找到 Maven，建议安装 Maven 3.9.9 并配置 PATH。' }
    & $mvn -v | Out-Host
    if ($LASTEXITCODE -ne 0) { throw 'Maven 无法运行，请检查 JAVA_HOME。' }
    if (!(Test-Path -LiteralPath "$root\pom.xml")) { throw '此目录为运行包，请解压增量包或在源码根目录构建。' }
    # 单独构建，运行中的 JAR 和 local 数据库均不参与 Maven 生命周期。
    $stage = Join-Path $state ('build-'+[guid]::NewGuid().ToString('N'))
    [IO.Directory]::CreateDirectory($stage) | Out-Null
    foreach ($part in @('pom.xml','src','demo_seed')) {
        Copy-Item -LiteralPath (Join-Path $root $part) -Destination $stage -Recurse
    }
    Push-Location -LiteralPath $stage
    try {
        Write-Host "独立构建目录 $stage"
        & $mvn -o -B package | Out-Host
        if ($LASTEXITCODE -ne 0) {
            throw '离线构建或测试失败，旧程序未动。若仅缺缓存，可在上方构建目录手动运行 mvn package 后重试。'
        }
    } finally { Pop-Location }
    return "$stage\target\trace-1.jar"
}

function Update-Java {
    $incoming = Join-Path $root 'incoming\trace-1.jar'
    $prebuilt = Test-Path -LiteralPath $incoming
    $next = if ($prebuilt) { $incoming } else { Build-Source }
    $digest = (Get-FileHash -LiteralPath $next).Hash
    if ($prebuilt -and $digest -ne (Get-Content -LiteralPath "$incoming.sha256" -Raw).Trim()) {
        throw '增量包校验失败，旧程序未动，请重新下载完整增量包。'
    }
    $hasOld = Test-Path -LiteralPath $jar
    if ($hasOld -and $digest -eq (Get-FileHash -LiteralPath $jar).Hash) {
        Write-Host 'JAR 内容未变化，无需重启。'
    } else {
        if (Get-OwnedProcess java) { Stop-Owned java }
        if (Test-Listening java) { throw '8080 有非脚本管理的服务，请在原 Java 窗口按 Ctrl+C 后再更新。' }
        [IO.Directory]::CreateDirectory((Split-Path $jar)) | Out-Null
        $backup = "$state\previous-$([guid]::NewGuid().ToString('N')).jar"
        $candidate = "$jar.$([guid]::NewGuid().ToString('N')).new"
        Copy-Item -LiteralPath $next -Destination $candidate
        if ($hasOld) { [IO.File]::Replace($candidate,$jar,$backup) }
        else { [IO.File]::Move($candidate,$jar) }
        try { Start-Managed java $java }
        catch {
            $reason = $_.Exception.Message
            if ($hasOld) {
                Stop-Owned java
                [IO.File]::Replace($backup,$jar,"$backup.failed")
                Write-Warning '新版启动失败，已恢复旧 JAR。'
                Start-Managed java $java
            }
            throw $reason
        }
    }
    if ($prebuilt) { Move-Item -LiteralPath $incoming -Destination "$state\applied-$digest.jar" -Force }
}

$guard = $null
try {
    [IO.Directory]::CreateDirectory($state) | Out-Null
    $guard = [IO.File]::Open("$state\operation.lock",'OpenOrCreate','ReadWrite','None')
    if ($Action -eq 'stop') {
        Stop-Owned java
        Stop-Owned bge
    } else {
        $java = Get-Java21
        if ($Action -eq 'update') { Update-Java }
        Start-Managed java $java
        try { Start-Model } catch { Write-Warning $_.Exception.Message }
        if (!$NoBrowser) { Start-Process $homepage }
    }
} catch {
    if ($NoBrowser) { throw }
    Write-Host "操作失败：$($_.Exception.Message)" -ForegroundColor Red
    exit 1
} finally {
    if ($guard) { $guard.Dispose() }
}
