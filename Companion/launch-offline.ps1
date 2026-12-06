param(
    [string]$McHome = (Join-Path $env:APPDATA '.minecraft'),
    [string]$Version = '26.3-NeoForge_26.3.0.103',
    [string]$Username = 'RpgTester',
    [string]$GameDirectory = (Join-Path $env:LOCALAPPDATA 'XiaoliziOfflineTest'),
    [switch]$SkipBuild,
    [switch]$DryRun
)

$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$projectRoot = Split-Path -Parent $here
$versionDir = Join-Path $McHome "versions\$Version"
$versionJsonPath = Join-Path $versionDir "$Version.json"
$versionJar = Join-Path $versionDir "$Version.jar"
$builtJar = Join-Path $here 'build\xiaolizi-companion-1.4.1-mc26.3.jar'

if ($Username -notmatch '^[A-Za-z0-9_]{3,16}$') {
    throw '离线用户名只能由 3 到 16 位英文字母、数字和下划线组成。'
}
if (-not (Test-Path -LiteralPath $versionJsonPath) -or -not (Test-Path -LiteralPath $versionJar)) {
    throw "找不到已安装的游戏版本：$versionDir"
}

$javac = 'C:\Program Files\Java\jdk-25.0.5.0.2\bin\javac.exe'
if (-not (Test-Path -LiteralPath $javac) -and $env:JAVA_HOME) {
    $javac = Join-Path $env:JAVA_HOME 'bin\javac.exe'
}
if (-not (Test-Path -LiteralPath $javac)) {
    $compiler = Get-Command javac -ErrorAction SilentlyContinue
    if ($compiler) { $javac = $compiler.Source }
}
if (-not (Test-Path -LiteralPath $javac)) {
    throw '找不到 JDK 25 的 javac。请安装 JDK 25，或设置 JAVA_HOME。'
}
$java = Join-Path (Split-Path -Parent $javac) 'java.exe'
if (-not (Test-Path -LiteralPath $java)) { throw "找不到 Java：$java" }

if (-not $DryRun) {
    $runningClient = Get-CimInstance Win32_Process -Filter "Name='java.exe'" |
        Where-Object { $_.CommandLine -and $_.CommandLine.IndexOf($GameDirectory, [StringComparison]::OrdinalIgnoreCase) -ge 0 }
    if ($runningClient) {
        throw "离线测试客户端仍在运行（PID $($runningClient[0].ProcessId)）。先关闭当前游戏，再重新运行此脚本以加载新版。"
    }
}

if (-not $SkipBuild) {
    Write-Host '[offline-test] 正在编译当前模组源码……' -ForegroundColor Cyan
    & (Join-Path $here 'build.ps1') -McHome $McHome -Version $Version -NoCopy
    if ($LASTEXITCODE -ne 0) { throw "模组编译失败，退出码 $LASTEXITCODE" }
}
if (-not (Test-Path -LiteralPath $builtJar)) {
    $builtJar = Join-Path $projectRoot 'mods\xiaolizi-companion-1.4.1-mc26.3.jar'
}
if (-not (Test-Path -LiteralPath $builtJar)) {
    throw "找不到模组 jar：$builtJar；请先运行 build.ps1 编译。"
}

$metadata = Get-Content -LiteralPath $versionJsonPath -Raw | ConvertFrom-Json
$libraryRoot = Join-Path $McHome 'libraries'
$architecture = [System.Runtime.InteropServices.RuntimeInformation]::OSArchitecture.ToString()
$javaArch = switch -Regex ($architecture) {
    'Arm64' { 'aarch64'; break }
    'X64' { 'x86_64'; break }
    default { 'x86'; break }
}

function Test-RuleMatch($Rule) {
    if ($Rule.os) {
        if ($Rule.os.name -and $Rule.os.name -ne 'windows') { return $false }
        if ($Rule.os.arch) {
            $pattern = [string]$Rule.os.arch
            if ($pattern -notmatch $javaArch -and $javaArch -notmatch $pattern) { return $false }
        }
        if ($Rule.os.version -and [string][Environment]::OSVersion.Version -notmatch [string]$Rule.os.version) {
            return $false
        }
        if ($Rule.os.versionRange) {
            $current = [Environment]::OSVersion.Version
            if ($Rule.os.versionRange.min -and $current -lt [version]$Rule.os.versionRange.min) { return $false }
            if ($Rule.os.versionRange.max -and $current -ge [version]$Rule.os.versionRange.max) { return $false }
        }
    }
    if ($Rule.features) { return $false }
    return $true
}

function Test-RulesAllow($Rules) {
    if (-not $Rules -or $Rules.Count -eq 0) { return $true }
    $allowed = $false
    foreach ($rule in $Rules) {
        if (Test-RuleMatch $rule) {
            $allowed = $rule.action -eq 'allow'
        }
    }
    return $allowed
}

function Add-ArgumentValue([System.Collections.Generic.List[string]]$Target, $Value) {
    if ($null -eq $Value) { return }
    if ($Value -is [System.Array]) {
        foreach ($part in $Value) { Add-ArgumentValue $Target $part }
    } else {
        $Target.Add([string]$Value)
    }
}

function Expand-LaunchArgument([string]$Value) {
    $Value = $Value.Replace('${auth_player_name}', $Username)
    $Value = $Value.Replace('${version_name}', $Version)
    $Value = $Value.Replace('${game_directory}', $GameDirectory)
    $Value = $Value.Replace('${assets_root}', (Join-Path $McHome 'assets'))
    $Value = $Value.Replace('${assets_index_name}', [string]$metadata.assetIndex.id)
    $Value = $Value.Replace('${auth_uuid}', '00000000-0000-0000-0000-000000000001')
    $Value = $Value.Replace('${auth_access_token}', '0')
    $Value = $Value.Replace('${clientid}', '0')
    $Value = $Value.Replace('${auth_xuid}', '0')
    $Value = $Value.Replace('${version_type}', 'offline-test')
    $Value = $Value.Replace('${natives_directory}', $nativeRoot)
    $Value = $Value.Replace('${launcher_name}', 'XiaoliziDirect')
    $Value = $Value.Replace('${launcher_version}', '1')
    $Value = $Value.Replace('${library_directory}', $libraryRoot)
    $Value = $Value.Replace('${classpath}', $classPath)
    return $Value
}

$libraries = @($metadata.libraries | Where-Object { Test-RulesAllow $_.rules })
$classPathEntries = [System.Collections.Generic.List[string]]::new()
$classPathEntries.Add($versionJar)
$nativeJars = [System.Collections.Generic.List[object]]::new()
$missing = [System.Collections.Generic.List[string]]::new()

foreach ($library in $libraries) {
    $name = [string]$library.name
    $isNative = $name -match ':natives-windows(-arm64)?$'
    if ($isNative) {
        $isCurrentArchitecture = ($javaArch -eq 'aarch64' -and $name.EndsWith(':natives-windows-arm64')) `
            -or ($javaArch -ne 'aarch64' -and $name.EndsWith(':natives-windows'))
        if ($isCurrentArchitecture -and $library.downloads.artifact.path) {
            $nativePath = Join-Path $libraryRoot ($library.downloads.artifact.path -replace '/', '\')
            if (Test-Path -LiteralPath $nativePath) {
                $nativeJars.Add([pscustomobject]@{ Name = $name; Path = $nativePath })
                $classPathEntries.Add($nativePath)
            } else {
                $missing.Add($nativePath)
            }
        }
        continue
    }
    if ($library.downloads.artifact.path) {
        $artifact = Join-Path $libraryRoot ($library.downloads.artifact.path -replace '/', '\')
        if (Test-Path -LiteralPath $artifact) {
            $classPathEntries.Add($artifact)
        } else {
            $missing.Add($artifact)
        }
    }
}
if ($missing.Count -gt 0) {
    throw "安装目录缺少 $($missing.Count) 个当前平台所需文件（例如：$($missing[0])）。请先完成该 NeoForge 版本的安装。"
}

$classPath = $classPathEntries -join ';'
$nativeRoot = Join-Path $GameDirectory 'natives'
foreach ($directory in @('java', 'lwjgl', 'jna', 'netty')) {
    New-Item -ItemType Directory -Force -Path (Join-Path $nativeRoot $directory) | Out-Null
}
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach ($native in $nativeJars) {
    $targetDir = if ($native.Name.StartsWith('org.lwjgl:')) {
        Join-Path $nativeRoot 'lwjgl'
    } elseif ($native.Name.StartsWith('net.java.dev.jna:')) {
        Join-Path $nativeRoot 'jna'
    } elseif ($native.Name.StartsWith('io.netty:')) {
        Join-Path $nativeRoot 'netty'
    } else {
        Join-Path $nativeRoot 'java'
    }
    $archive = [System.IO.Compression.ZipFile]::OpenRead($native.Path)
    try {
        foreach ($entry in $archive.Entries) {
            if ([string]::IsNullOrEmpty($entry.Name) -or $entry.FullName.StartsWith('META-INF/')) { continue }
            $destination = Join-Path $targetDir ($entry.FullName -replace '/', '\')
            $parent = Split-Path -Parent $destination
            if (-not (Test-Path -LiteralPath $parent)) {
                New-Item -ItemType Directory -Force -Path $parent | Out-Null
            }
            $destinationExists = Test-Path -LiteralPath $destination
            $destinationMatches = $destinationExists -and (Get-Item -LiteralPath $destination).Length -eq $entry.Length
            if (-not $destinationMatches) {
                [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $destination, $true)
            }
            if ([System.IO.Path]::GetExtension($entry.Name) -ieq '.dll') {
                $flatDestination = Join-Path (Join-Path $nativeRoot 'java') $entry.Name
                $flatExists = Test-Path -LiteralPath $flatDestination
                $flatMatches = $flatExists -and (Get-Item -LiteralPath $flatDestination).Length -eq $entry.Length
                if (-not $flatMatches) {
                    [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $flatDestination, $true)
                }
            }
        }
    } finally {
        $archive.Dispose()
    }
}

$modsDirectory = Join-Path $GameDirectory 'mods'
New-Item -ItemType Directory -Force -Path $modsDirectory | Out-Null
Copy-Item -LiteralPath $builtJar -Destination (Join-Path $modsDirectory ([System.IO.Path]::GetFileName($builtJar))) -Force
New-Item -ItemType Directory -Force -Path (Join-Path $GameDirectory 'assets') | Out-Null
$assetIndex = Join-Path $McHome "assets\indexes\$($metadata.assetIndex.id).json"
if (-not (Test-Path -LiteralPath $assetIndex)) {
    throw "找不到资源索引：$assetIndex；请先安装或启动一次这个游戏版本以下载资源。"
}

$jvmArguments = [System.Collections.Generic.List[string]]::new()
if ($metadata.arguments.'default-user-jvm') {
    foreach ($argument in $metadata.arguments.'default-user-jvm') {
        if ($argument -is [string]) {
            Add-ArgumentValue $jvmArguments $argument
        } elseif (Test-RulesAllow $argument.rules) {
            Add-ArgumentValue $jvmArguments $argument.value
        }
    }
} else {
    Add-ArgumentValue $jvmArguments @('-Xms1G', '-Xmx4G')
}
foreach ($argument in $metadata.arguments.jvm) {
    if ($argument -is [string]) {
        Add-ArgumentValue $jvmArguments $argument
    } elseif (Test-RulesAllow $argument.rules) {
        Add-ArgumentValue $jvmArguments $argument.value
    }
}
$jvmArguments = @($jvmArguments | ForEach-Object { Expand-LaunchArgument $_ })

$gameArguments = [System.Collections.Generic.List[string]]::new()
foreach ($argument in $metadata.arguments.game) {
    if ($argument -is [string]) {
        Add-ArgumentValue $gameArguments $argument
    } elseif (Test-RulesAllow $argument.rules) {
        Add-ArgumentValue $gameArguments $argument.value
    }
}
$gameArguments = @($gameArguments | ForEach-Object { Expand-LaunchArgument $_ })

if (-not $metadata.mainClass) { throw '版本 JSON 缺少 mainClass。' }
Write-Host "[offline-test] NeoForge $Version · 离线用户名 $Username" -ForegroundColor Green
Write-Host "[offline-test] 游戏目录：$GameDirectory"
Write-Host "[offline-test] classpath 项目：$($classPathEntries.Count) · Windows 原生库：$($nativeJars.Count)"
if ($DryRun) {
    Write-Host "[offline-test] DryRun：参数已生成，未启动游戏。"
    return
}

Push-Location $GameDirectory
try {
    & $java @jvmArguments $metadata.mainClass @gameArguments
    if ($LASTEXITCODE -ne 0) { throw "Minecraft 退出码：$LASTEXITCODE" }
} finally {
    Pop-Location
}
