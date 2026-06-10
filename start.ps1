<#
.SYNOPSIS
    WriterHub startup script
.DESCRIPTION
    Start backend (Spring Boot) and frontend (Vite) on new ports.
    Backend: 9090  Frontend: 5180
#>

# -- Config --
$BACKEND_PORT  = 9090
$FRONTEND_PORT = 5180
$PROJECT_ROOT  = $PSScriptRoot
$FRONTEND_DIR  = Join-Path $PROJECT_ROOT "frontend"

# -- Helpers --
function Write-Tag($tag, $color, $msg) {
    Write-Host "[$tag] " -ForegroundColor $color -NoNewline
    Write-Host $msg
}

function Test-PortInUse($port) {
    $conn = Get-NetTCPConnection -LocalPort $port -ErrorAction SilentlyContinue
    return $null -ne $conn
}

# -- Cleanup --
$script:BackendJob  = $null
$script:FrontendJob = $null

function Stop-Services {
    Write-Tag "SHUTDOWN" Yellow "Stopping all services..."
    if ($script:BackendJob) {
        Stop-Job   -Id $script:BackendJob.Id  -ErrorAction SilentlyContinue
        Remove-Job -Id $script:BackendJob.Id  -ErrorAction SilentlyContinue
        Write-Tag "SHUTDOWN" Yellow "Backend stopped"
    }
    if ($script:FrontendJob) {
        Stop-Job   -Id $script:FrontendJob.Id -ErrorAction SilentlyContinue
        Remove-Job -Id $script:FrontendJob.Id -ErrorAction SilentlyContinue
        Write-Tag "SHUTDOWN" Yellow "Frontend stopped"
    }
    Write-Tag "SHUTDOWN" Green "All services stopped. Bye!"
}

# -- Main --
function Start-WriterHub {
    Write-Host ""
    Write-Host "========================================" -ForegroundColor Cyan
    Write-Host "   WriterHub  Startup Script"            -ForegroundColor Cyan
    Write-Host "========================================" -ForegroundColor Cyan
    Write-Host ""

    # Port check
    if (Test-PortInUse $BACKEND_PORT) {
        Write-Tag "ERROR" Red "Backend port $BACKEND_PORT is already in use!"
        return
    }
    if (Test-PortInUse $FRONTEND_PORT) {
        Write-Tag "ERROR" Red "Frontend port $FRONTEND_PORT is already in use!"
        return
    }

    Write-Tag "CONFIG" Cyan "Backend  port: $BACKEND_PORT"
    Write-Tag "CONFIG" Cyan "Frontend port: $FRONTEND_PORT"
    Write-Host ""

    # Start backend
    Write-Tag "BACKEND" Green "Starting Spring Boot..."
    $script:BackendJob = Start-Job -Name "Backend" -ScriptBlock {
        param($root, $port)
        Set-Location $root
        & mvn spring-boot:run -DskipTests "-Dspring-boot.run.arguments=--server.port=$port" 2>&1
    } -ArgumentList $PROJECT_ROOT, $BACKEND_PORT

    # Start frontend
    Write-Tag "FRONTEND" Green "Starting Vite..."
    $script:FrontendJob = Start-Job -Name "Frontend" -ScriptBlock {
        param($dir, $port, $apiBase)
        Set-Location $dir
        $env:VITE_API_BASE_URL = $apiBase
        & npx vite --host 127.0.0.1 --port $port 2>&1
    } -ArgumentList $FRONTEND_DIR, $FRONTEND_PORT, "http://127.0.0.1:$BACKEND_PORT"

    # Wait
    Write-Host ""
    Write-Tag "WAIT" Cyan "Waiting for services to be ready..."
    Start-Sleep -Seconds 8

    $backendRunning  = $script:BackendJob.State  -eq "Running"
    $frontendRunning = $script:FrontendJob.State -eq "Running"

    Write-Host ""
    Write-Host "========================================" -ForegroundColor Green
    Write-Host "   Service Status"                        -ForegroundColor Green
    Write-Host "----------------------------------------" -ForegroundColor Green

    if ($backendRunning) {
        Write-Host "   Backend : http://127.0.0.1:$BACKEND_PORT"  -ForegroundColor Yellow
    } else {
        Write-Host "   Backend : FAILED" -ForegroundColor Red
    }

    if ($frontendRunning) {
        Write-Host "   Frontend: http://127.0.0.1:$FRONTEND_PORT" -ForegroundColor Yellow
    } else {
        Write-Host "   Frontend: FAILED" -ForegroundColor Red
    }

    Write-Host "========================================" -ForegroundColor Green
    Write-Host ""
    Write-Tag "TIP" Cyan "Press Ctrl+C to stop all services"
    Write-Host ""

    # Stream logs
    try {
        while ($true) {
            Receive-Job -Id $script:BackendJob.Id  -ErrorAction SilentlyContinue | ForEach-Object {
                Write-Tag "BACKEND" DarkGray $_
            }
            Receive-Job -Id $script:FrontendJob.Id -ErrorAction SilentlyContinue | ForEach-Object {
                Write-Tag "FRONTEND" DarkGray $_
            }

            if ($script:BackendJob.State -ne "Running" -and $backendRunning) {
                Write-Tag "ERROR" Red "Backend exited unexpectedly!"
                $backendRunning = $false
            }
            if ($script:FrontendJob.State -ne "Running" -and $frontendRunning) {
                Write-Tag "ERROR" Red "Frontend exited unexpectedly!"
                $frontendRunning = $false
            }
            if (-not $backendRunning -and -not $frontendRunning) {
                Write-Tag "ERROR" Red "All services have exited"
                break
            }

            Start-Sleep -Seconds 2
        }
    }
    finally {
        Stop-Services
    }
}

# -- Entry --
try {
    Start-WriterHub
}
finally {
    Stop-Services
}
