param(
    [string]$Region = "us-east-1",
    [string]$FunctionName = "piko-x-api-relay",
    [string]$RoleName = "piko-x-api-relay-role"
)

$ErrorActionPreference = "Stop"

$awsCmd = Get-Command aws -ErrorAction SilentlyContinue
$aws = if ($awsCmd) { $awsCmd.Source } elseif (Test-Path "C:\Program Files\Amazon\AWSCLIV2\aws.exe") { "C:\Program Files\Amazon\AWSCLIV2\aws.exe" } else { throw "AWS CLI not found. Install Amazon.AWSCLI and restart your terminal." }

Write-Host "Checking AWS credentials..."
$identity = & $aws sts get-caller-identity --output json 2>$null | ConvertFrom-Json
if (-not $identity.Account) {
    throw "AWS CLI is not authenticated. Run 'aws configure' (or 'aws sso login' / 'aws login') first."
}
Write-Host "Using AWS Account: $($identity.Account) in region $Region"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$sourceJs = Join-Path $scriptDir "aws_lambda_relay.mjs"
if (-not (Test-Path $sourceJs)) {
    throw "Missing $sourceJs"
}

$tmpDir = Join-Path $env:TEMP "piko-x-api-relay-build"
Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $tmpDir
New-Item -ItemType Directory -Force -Path $tmpDir | Out-Null
Copy-Item $sourceJs (Join-Path $tmpDir "index.mjs")
$zipPath = Join-Path $tmpDir "function.zip"
Compress-Archive -Path (Join-Path $tmpDir "index.mjs") -DestinationPath $zipPath -Force

# Ensure IAM execution role exists.
$roleArn = $null
try {
    $roleJson = & $aws iam get-role --role-name $RoleName --output json 2>$null | ConvertFrom-Json
    $roleArn = $roleJson.Role.Arn
} catch {}

if (-not $roleArn) {
    Write-Host "Creating IAM role $RoleName..."
    $trustPolicy = '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"lambda.amazonaws.com"},"Action":"sts:AssumeRole"}]}'
    $trustFile = Join-Path $tmpDir "trust.json"
    Set-Content -Path $trustFile -Value $trustPolicy -NoNewline -Encoding ascii
    $roleJson = & $aws iam create-role --role-name $RoleName --assume-role-policy-document "file://$trustFile" --output json | ConvertFrom-Json
    $roleArn = $roleJson.Role.Arn
    & $aws iam attach-role-policy --role-name $RoleName --policy-arn "arn:aws:iam::aws:policy/service-role/AWSLambdaBasicExecutionRole" | Out-Null
    Write-Host "Waiting 10s for IAM role propagation..."
    Start-Sleep -Seconds 10
}

# Create or update Lambda function.
$exists = $false
try {
    & $aws lambda get-function --function-name $FunctionName --region $Region --output json 2>$null | Out-Null
    if ($LASTEXITCODE -eq 0) { $exists = $true }
} catch {}

if (-not $exists) {
    Write-Host "Creating Lambda function $FunctionName..."
    & $aws lambda create-function `
        --function-name $FunctionName `
        --runtime nodejs22.x `
        --architectures arm64 `
        --role $roleArn `
        --handler index.handler `
        --timeout 15 `
        --memory-size 256 `
        --zip-file "fileb://$zipPath" `
        --region $Region | Out-Null
} else {
    Write-Host "Updating Lambda function $FunctionName..."
    & $aws lambda update-function-code `
        --function-name $FunctionName `
        --zip-file "fileb://$zipPath" `
        --region $Region | Out-Null
    & $aws lambda wait function-updated --function-name $FunctionName --region $Region
    & $aws lambda update-function-configuration `
        --function-name $FunctionName `
        --runtime nodejs22.x `
        --timeout 15 `
        --memory-size 256 `
        --region $Region | Out-Null
}

& $aws lambda wait function-active-v2 --function-name $FunctionName --region $Region

# Ensure Function URL exists with AuthType NONE.
$funcUrl = $null
try {
    $urlInfo = & $aws lambda get-function-url-config --function-name $FunctionName --region $Region --output json 2>$null | ConvertFrom-Json
    $funcUrl = $urlInfo.FunctionUrl
} catch {}

if (-not $funcUrl) {
    Write-Host "Creating Function URL..."
    $urlInfo = & $aws lambda create-function-url-config `
        --function-name $FunctionName `
        --auth-type NONE `
        --region $Region `
        --output json | ConvertFrom-Json
    $funcUrl = $urlInfo.FunctionUrl
}

# Ensure public invoke permissions for Function URL (ignore if already present).
try {
    & $aws lambda add-permission `
        --function-name $FunctionName `
        --statement-id FunctionUrlAllowPublicAccess `
        --action lambda:InvokeFunctionUrl `
        --principal "*" `
        --function-url-auth-type NONE `
        --region $Region 2>$null | Out-Null
} catch {}
try {
    & $aws lambda add-permission `
        --function-name $FunctionName `
        --statement-id FunctionAllowPublicUrlInvoke `
        --action lambda:InvokeFunction `
        --principal "*" `
        --invoked-via-function-url `
        --region $Region 2>$null | Out-Null
} catch {}

$cleanUrl = $funcUrl.TrimEnd("/")
Write-Host ""
Write-Host "Deployed successfully!" -ForegroundColor Green
Write-Host "Paste this into Piko Settings -> Content -> Withheld bypass -> API relay URL:"
Write-Host $cleanUrl -ForegroundColor Cyan
