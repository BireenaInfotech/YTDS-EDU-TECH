# Start the backend for local Android testing.
#
# Usage (from the "ytds backend" folder):   .\run_dev.ps1
#
# The server listens only on 127.0.0.1, so nobody else on your Wi-Fi can reach
# it. The phone (USB debugging on) or emulator reaches it through adb reverse:
# its 127.0.0.1:8001 is forwarded to this PC's 127.0.0.1:8001.

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
$adb = Join-Path $sdk "platform-tools\adb.exe"

if (Test-Path $adb) {
    $devices = & $adb devices | Select-String "\tdevice$"
    if ($devices) {
        & $adb reverse tcp:8001 tcp:8001 | Out-Null
        # Study Materials: the app calls port 8000, the Admin Panel runs on 8002 (run_admin.ps1).
        & $adb reverse tcp:8000 tcp:8002 | Out-Null
        Write-Host "adb reverse set up for $($devices.Count) device(s): phone 127.0.0.1:8001 -> PC 8001 (backend), 8000 -> PC 8002 (Admin Panel)" -ForegroundColor Green
    } else {
        Write-Host "No Android device found. Connect the phone by USB (USB debugging ON) or start an emulator, then run this script again." -ForegroundColor Yellow
    }
} else {
    Write-Host "adb not found at $adb. Set ANDROID_HOME to your Android SDK folder." -ForegroundColor Yellow
}

& .\.venv\Scripts\python -m uvicorn app.main:app --host 127.0.0.1 --port 8001 --reload
