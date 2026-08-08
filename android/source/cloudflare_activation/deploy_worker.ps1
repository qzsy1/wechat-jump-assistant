# Cloudflare Worker 一键部署脚本
# 用法: powershell -ExecutionPolicy Bypass -File deploy_worker.ps1 -ApiToken "你的Token"

param(
    [Parameter(Mandatory=$true)]
    [string]$ApiToken
)

$ErrorActionPreference = "Stop"

# --- 路径设置 ---
$NodePath = "C:\Users\xlq\.workbuddy\binaries\node\versions\20.18.0.installing.19588.__extract_temp__\node-v20.18.0-win-x64"
$env:PATH = "$NodePath;$env:PATH"
$env:CLOUDFLARE_API_TOKEN = $ApiToken

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$Wrangler = "$NodePath\wrangler.cmd"

Set-Location $ScriptDir

Write-Host ""
Write-Host "=========================================" -ForegroundColor Cyan
Write-Host "  Cloudflare Worker 部署脚本" -ForegroundColor Cyan
Write-Host "=========================================" -ForegroundColor Cyan
Write-Host ""

# --- Step 1: 验证 Token ---
Write-Host "[1/7] 验证 Cloudflare API Token..." -ForegroundColor Yellow
$accountInfo = & $Wrangler whoami 2>&1
if ($LASTEXITCODE -ne 0) {
    Write-Host "Token 验证失败！请检查 Token 是否正确。" -ForegroundColor Red
    Write-Host $accountInfo
    exit 1
}
Write-Host "Token 验证成功！" -ForegroundColor Green
Write-Host ""

# --- Step 2: 创建 D1 数据库 ---
Write-Host "[2/7] 创建 D1 数据库 wechat-jump-activation..." -ForegroundColor Yellow
$dbOutput = & $Wrangler d1 create wechat-jump-activation 2>&1
Write-Host $dbOutput

# 提取 database_id
$dbId = ""
foreach ($line in $dbOutput -split "`n") {
    if ($line -match "database_id\s*=\s*""([a-f0-9-]+)""") {
        $dbId = $Matches[1]
    }
    if ($line -match "database_id\s*=\s*(\S+)") {
        $dbId = $Matches[1].Trim('"').Trim("'")
    }
}

if ($dbId -eq "") {
    # 数据库可能已存在，尝试从 list 获取
    Write-Host "数据库可能已存在，尝试获取 database_id..." -ForegroundColor Yellow
    $listOutput = & $Wrangler d1 list --json 2>&1
    try {
        $dbList = $listOutput | ConvertFrom-Json
        $db = $dbList | Where-Object { $_.name -eq "wechat-jump-activation" }
        if ($db) {
            $dbId = $db.uuid
        }
    } catch {
        # 非JSON输出，尝试正则提取
        foreach ($line in $listOutput -split "`n") {
            if ($line -match "wechat-jump-activation.*?([a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12})") {
                $dbId = $Matches[1]
            }
        }
    }
}

if ($dbId -eq "") {
    Write-Host "无法获取 database_id，请手动检查。" -ForegroundColor Red
    exit 1
}
Write-Host "Database ID: $dbId" -ForegroundColor Green
Write-Host ""

# --- Step 3: 更新 wrangler.jsonc ---
Write-Host "[3/7] 更新 wrangler.jsonc 配置..." -ForegroundColor Yellow
$wranglerConfig = Get-Content "$ScriptDir\wrangler.jsonc" -Raw -Encoding UTF8
if ($wranglerConfig -notmatch "database_id") {
    $wranglerConfig = $wranglerConfig -replace '"database_name": "wechat-jump-activation"', "`"database_name`": `"wechat-jump-activation`",`n      `"database_id`": `"$dbId`""
    [System.IO.File]::WriteAllText("$ScriptDir\wrangler.jsonc", $wranglerConfig, [System.Text.Encoding]::UTF8)
    Write-Host "已添加 database_id 到 wrangler.jsonc" -ForegroundColor Green
} else {
    Write-Host "wrangler.jsonc 已包含 database_id，跳过" -ForegroundColor Green
}
Write-Host ""

# --- Step 4: 创建数据库表 ---
Write-Host "[4/7] 创建数据库表结构..." -ForegroundColor Yellow
& $Wrangler d1 execute wechat-jump-activation --remote --file="$ScriptDir\schema.sql" 2>&1
Write-Host "表结构创建完成" -ForegroundColor Green
Write-Host ""

# --- Step 5: 导入激活码 ---
Write-Host "[5/7] 导入 100 条激活码..." -ForegroundColor Yellow
& $Wrangler d1 execute wechat-jump-activation --remote --file="$ScriptDir\private\activation_codes.sql" 2>&1
Write-Host "激活码导入完成" -ForegroundColor Green
Write-Host ""

# --- Step 6: 设置 CODE_PEPPER 密钥 ---
Write-Host "[6/7] 设置 CODE_PEPPER 密钥..." -ForegroundColor Yellow
$pepper = [System.IO.File]::ReadAllText("$ScriptDir\private\code_pepper.txt").Trim()
$pepper | & $Wrangler secret put CODE_PEPPER 2>&1
Write-Host "密钥设置完成" -ForegroundColor Green
Write-Host ""

# --- Step 7: 部署 Worker ---
Write-Host "[7/7] 部署 Worker..." -ForegroundColor Yellow
$deployOutput = & $Wrangler deploy 2>&1
Write-Host $deployOutput

# 提取 Worker URL
$workerUrl = ""
foreach ($line in $deployOutput -split "`n") {
    if ($line -match "(https://[a-z0-9-]+\.workers\.dev)") {
        $workerUrl = $Matches[1]
    }
}

Write-Host ""
Write-Host "=========================================" -ForegroundColor Green
Write-Host "  部署完成！" -ForegroundColor Green
Write-Host "=========================================" -ForegroundColor Green
if ($workerUrl -ne "") {
    Write-Host ""
    Write-Host "Worker URL: $workerUrl" -ForegroundColor Cyan
    Write-Host ""
    Write-Host "请将此 URL 设置到 build.gradle 中的 ACTIVATION_SERVER_URL" -ForegroundColor Yellow
    Write-Host "当前值: https://activation.invalid" -ForegroundColor Gray
    Write-Host "替换为: $workerUrl" -ForegroundColor Gray
}
Write-Host ""
