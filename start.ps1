<#
.SYNOPSIS
    Start the WriterHub backend and frontend together.

.USAGE
    powershell -ExecutionPolicy Bypass -File .\start.ps1

    Or from PowerShell:
    . .\start.ps1
    start
#>

$ErrorActionPreference = "Stop"

function Write-Tag {
    param(
        [Parameter(Mandatory = $true)][string]$Tag,
        [Parameter(Mandatory = $true)][ConsoleColor]$Color,
        [Parameter(Mandatory = $true)][AllowEmptyString()][string]$Message
    )

    Write-Host "[$Tag] " -ForegroundColor $Color -NoNewline
    Write-Host $Message
}

function Test-CommandExists {
    param([Parameter(Mandatory = $true)][string]$Name)
    return $null -ne (Get-Command $Name -ErrorAction SilentlyContinue)
}

function Test-PortInUse {
    param([Parameter(Mandatory = $true)][int]$Port)
    return $null -ne (Get-NetTCPConnection -LocalPort $Port -ErrorAction SilentlyContinue)
}

function Stop-WriterHubJobs {
    param(
        [System.Management.Automation.Job]$BackendJob,
        [System.Management.Automation.Job]$FrontendJob
    )

    foreach ($job in @($BackendJob, $FrontendJob)) {
        if ($null -eq $job) {
            continue
        }

        Stop-Job -Id $job.Id -ErrorAction SilentlyContinue
        Remove-Job -Id $job.Id -Force -ErrorAction SilentlyContinue
    }
}

function Start-WriterHub {
    param(
        [int]$BackendPort = 9090,
        [int]$FrontendPort = 5180
    )

    $projectRoot = $PSScriptRoot
    if ([string]::IsNullOrWhiteSpace($projectRoot)) {
        $projectRoot = (Get-Location).Path
    }
    $frontendDir = Join-Path $projectRoot "frontend"
    $apiBaseUrl = "http://127.0.0.1:$BackendPort"

    Write-Host ""
    Write-Host "========================================" -ForegroundColor Cyan
    Write-Host "   WriterHub Startup" -ForegroundColor Cyan
    Write-Host "========================================" -ForegroundColor Cyan
    Write-Host ""

    if (-not (Test-Path (Join-Path $projectRoot "pom.xml"))) {
        throw "Cannot find pom.xml in $projectRoot"
    }
    if (-not (Test-Path (Join-Path $frontendDir "package.json"))) {
        throw "Cannot find frontend/package.json in $projectRoot"
    }
    if (-not (Test-CommandExists "mvn")) {
        throw "Maven command 'mvn' was not found. Install Maven or add it to PATH."
    }
    if (-not (Test-CommandExists "npm")) {
        throw "Node command 'npm' was not found. Install Node.js or add it to PATH."
    }
    if (-not (Test-Path (Join-Path $frontendDir "node_modules"))) {
        throw "frontend/node_modules was not found. Run 'npm install' in the frontend directory first."
    }
    if (Test-PortInUse $BackendPort) {
        throw "Backend port $BackendPort is already in use."
    }
    if (Test-PortInUse $FrontendPort) {
        throw "Frontend port $FrontendPort is already in use."
    }

    Write-Tag "CONFIG" Cyan "Backend:  http://127.0.0.1:$BackendPort"
    Write-Tag "CONFIG" Cyan "Frontend: http://127.0.0.1:$FrontendPort"
    Write-Tag "CONFIG" Cyan "API base: $apiBaseUrl"
    Write-Host ""

    $backendJob = $null
    $frontendJob = $null

    try {
        Write-Tag "BACKEND" Green "Starting Spring Boot..."
        $backendJob = Start-Job -Name "writerhub-backend" -ScriptBlock {
            param($Root, $Port)
            Set-Location $Root
            & mvn spring-boot:run "-Dmaven.test.skip=true" "-Dspring-boot.run.arguments=--server.port=$Port"
        } -ArgumentList $projectRoot, $BackendPort

        Write-Tag "FRONTEND" Green "Starting Vite..."
        $frontendJob = Start-Job -Name "writerhub-frontend" -ScriptBlock {
            param($FrontendRoot, $Port, $ApiBase)
            Set-Location $FrontendRoot
            $env:VITE_API_BASE_URL = $ApiBase
            & npm run dev -- --host 127.0.0.1 --port $Port
        } -ArgumentList $frontendDir, $FrontendPort, $apiBaseUrl

        Write-Host ""
        Write-Tag "READY" Green "Services are starting. Open http://127.0.0.1:$FrontendPort"
        Write-Tag "TIP" Yellow "Press Ctrl+C to stop both services."
        Write-Host ""

        while ($true) {
            Receive-Job -Id $backendJob.Id -ErrorAction SilentlyContinue | ForEach-Object {
                Write-Tag "BACKEND" DarkGray "$_"
            }
            Receive-Job -Id $frontendJob.Id -ErrorAction SilentlyContinue | ForEach-Object {
                Write-Tag "FRONTEND" DarkGray "$_"
            }

            if ($backendJob.State -notin @("Running", "NotStarted")) {
                Receive-Job -Id $backendJob.Id -ErrorAction SilentlyContinue | ForEach-Object {
                    Write-Tag "BACKEND" DarkGray "$_"
                }
                throw "Backend exited with state: $($backendJob.State)"
            }
            if ($frontendJob.State -notin @("Running", "NotStarted")) {
                Receive-Job -Id $frontendJob.Id -ErrorAction SilentlyContinue | ForEach-Object {
                    Write-Tag "FRONTEND" DarkGray "$_"
                }
                throw "Frontend exited with state: $($frontendJob.State)"
            }

            Start-Sleep -Seconds 1
        }
    }
    finally {
        Write-Host ""
        Write-Tag "STOP" Yellow "Stopping WriterHub services..."
        Stop-WriterHubJobs -BackendJob $backendJob -FrontendJob $frontendJob
        Write-Tag "STOP" Green "Done."
    }
}

if ($MyInvocation.InvocationName -ne ".") {
    Start-WriterHub
} else {
    Set-Alias -Name start -Value Start-WriterHub -Option AllScope -Force
}
