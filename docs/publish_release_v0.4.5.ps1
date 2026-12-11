# =============================================================================
# IridesWave v0.4.5 · GitHub Release 发布脚本
#
# 用途：提交 0.4.5 全部改动 → 打 v0.4.5 标签 → 推送 → 创建 GitHub Release
#       → 上传三个 Release APK。
#
# 前置条件（二选一）：
#   1) 已安装 GitHub CLI 并登录：  gh auth login
#   2) 设置环境变量（推荐，PAT 需要 repo 权限）：
#        $env:GH_TOKEN = "ghp_xxx"
#
# 用法（在 IridesWave 目录下）：
#   pwsh -File docs\publish_release_v0.4.5.ps1
#   pwsh -File docs\publish_release_v0.4.5.ps1 -DryRun     # 只打印将执行的操作
#
# 说明：
#   - .gitignore 已排除 *.apk / *.jks / keystore.properties / *.onnx / *.log，
#     因此提交不会包含签名密钥、安装包或模型权重。
#   - 三个 APK 通过 API 作为 Release 附件上传，不进入 Git 仓库。
# =============================================================================
[CmdletBinding()]
param(
    [string]$Tag = "v0.4.5",
    [string]$ReleaseName = "v0.4.5",
    [string]$Repo = "Afufuafa/IridesWave",
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"

function Step($msg) { Write-Host "`n==> $msg" -ForegroundColor Cyan }
function Info($msg) { Write-Host "    $msg" -ForegroundColor Gray }

# ---------------------------------------------------------------------------
# 0. 基本校验
# ---------------------------------------------------------------------------
$repoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $repoRoot
try {
    $versionName = (Select-String -Path "app/build.gradle.kts" -Pattern 'versionName = "(.+)"').Matches[0].Groups[1].Value
    $versionCode = (Select-String -Path "app/build.gradle.kts" -Pattern 'versionCode = (\d+)').Matches[0].Groups[1].Value
    if ($versionName -ne "0.4.5") { throw "app/build.gradle.kts 版本号为 $versionName，期望 0.4.5" }
    if ($versionCode -ne "52") { throw "versionCode 为 $versionCode，期望 52" }

    $apks = @(
        @{ Path = "app/build/outputs/apk/release/app-arm64-v8a-release.apk"; Name = "IridesWave-$Tag-arm64-v8a-release.apk" },
        @{ Path = "app/build/outputs/apk/release/app-universal-release.apk"; Name = "IridesWave-$Tag-universal-release.apk" },
        @{ Path = "app/build/outputs/apk/release/app-x86_64-release.apk";    Name = "IridesWave-$Tag-x86_64-release.apk" }
    )
    foreach ($a in $apks) {
        if (-not (Test-Path $a.Path)) { throw "缺少 APK：$($a.Path)，请先执行 .\gradlew.bat :app:assembleRelease" }
    }

    $bodyPath = "docs/RELEASE_v0.4.5.md"
    if (-not (Test-Path $bodyPath)) { throw "缺少 Release 说明文档：$bodyPath" }

    # ---------------------------------------------------------------------
    # 1. 生成 Release 正文（追加 APK 校验和，沿用 v0.4.3 的写法）
    # ---------------------------------------------------------------------
    Step "生成 Release 正文"
    $sha = foreach ($a in $apks) {
        $h = (Get-FileHash $a.Path -Algorithm SHA256).Hash.ToLower()
        "$h  $($a.Name)"
    }
    $body = (Get-Content $bodyPath -Raw).TrimEnd() + "`n`n``````text`n" + ($sha -join "`n") + "`n``````"
    $tmpBody = Join-Path $env:TEMP "irideswave-release-v0.4.5.md"
    Set-Content -Path $tmpBody -Value $body -Encoding utf8
    Info "正文长度：$($body.Length) 字符 -> $tmpBody"

    # ---------------------------------------------------------------------
    # 2. 提交 + 打标签
    # ---------------------------------------------------------------------
    Step "提交 0.4.5 全部改动并打标签 $Tag"
    $dirty = git status --porcelain
    if ($dirty) {
        Info "待提交文件数：$(($dirty | Measure-Object).Count)"
        if (-not $DryRun) {
            git add -A
            git commit -m "Release $Tag (Build $versionCode): dockable workspace, global UI scaling, floating-piano aftertouch, recording pipeline fixes" | Out-Null
        }
    } else {
        Info "工作区干净，跳过提交"
    }
    $existingTag = git tag -l $Tag
    if ($existingTag) {
        Info "标签 $Tag 已存在，跳过创建"
    } elseif (-not $DryRun) {
        git tag -a $Tag -m "IridesWave $Tag (Build $versionCode)"
    }

    if ($DryRun) {
        Step "DryRun：以下为将执行的操作（未实际执行）"
        Info "git push origin HEAD --follow-tags"
        Info "POST https://api.github.com/repos/$Repo/releases  (tag_name=$Tag, name=$ReleaseName, body=docs/RELEASE_v0.4.5.md)"
        foreach ($a in $apks) { Info "上传附件 $($a.Name)" }
        return
    }

    # ---------------------------------------------------------------------
    # 3. 推送分支与标签
    # ---------------------------------------------------------------------
    Step "推送源码与标签"
    $branch = (git rev-parse --abbrev-ref HEAD).Trim()
    git push origin $branch | Out-Null
    git push origin $Tag | Out-Null
    Info "已推送 $branch 与 $Tag"

    # ---------------------------------------------------------------------
    # 4. 创建 Release 并上传附件
    # ---------------------------------------------------------------------
    Step "创建 GitHub Release"
    $token = $env:GH_TOKEN
    if (-not $token) { $token = $env:GITHUB_TOKEN }
    if (-not $token) { throw "缺少 GH_TOKEN / GITHUB_TOKEN，无法调用 GitHub API 创建 Release（源码与标签已推送成功）" }

    $headers = @{
        "User-Agent"    = "irideswave-release-script"
        "Accept"        = "application/vnd.github+json"
        "Authorization" = "Bearer $token"
    }

    # 若已存在同标签 Release 则复用，避免 422
    $existing = $null
    try {
        $existing = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases/tags/$Tag" -Headers $headers -TimeoutSec 45
        Info "Release $Tag 已存在，复用该 Release（id=$($existing.id)）"
    } catch {
        $existing = $null
    }

    if (-not $existing) {
        $payload = @{
            tag_name         = $Tag
            name             = $ReleaseName
            body             = (Get-Content $tmpBody -Raw)
            draft            = $false
            prerelease       = $false
            generate_release_notes = $false
        } | ConvertTo-Json -Depth 4
        $release = Invoke-RestMethod -Method Post `
            -Uri "https://api.github.com/repos/$Repo/releases" `
            -Headers $headers -Body $payload -ContentType "application/json; charset=utf-8" -TimeoutSec 90
        Info "Release 创建成功：$($release.html_url)"
    } else {
        $release = $existing
    }

    Step "上传 APK 附件"
    foreach ($a in $apks) {
        $uploadUrl = $release.upload_url.Replace("{?name,label}", "?name=" + [uri]::EscapeDataString($a.Name))
        $sizeMb = [math]::Round((Get-Item $a.Path).Length / 1MB, 1)
        Info "上传 $($a.Name) ($sizeMb MB)…"
        $asset = Invoke-RestMethod -Method Post -Uri $uploadUrl -Headers @{
            "User-Agent"    = "irideswave-release-script"
            "Accept"        = "application/vnd.github+json"
            "Authorization" = "Bearer $token"
        } -ContentType "application/vnd.android.package-archive" -InFile $a.Path -TimeoutSec 1800
        Info "已上传：$($asset.browser_download_url)"
    }

    Step "完成"
    Write-Host "Release 地址：$($release.html_url)" -ForegroundColor Green
}
finally {
    Pop-Location
}
