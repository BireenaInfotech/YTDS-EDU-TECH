# Start the Admin Panel (separate repo) for local testing: http://127.0.0.1:8002
#
# Usage (from the "ytds backend" folder):   .\run_admin.ps1
# If the Admin Panel is in another folder:   .\run_admin.ps1 -AdminPath "D:\path\to\admin"
#
# The port must match ADMIN_API_URL in .env.

param(
    [string]$AdminPath = (Join-Path $PSScriptRoot "..\..\YDTS-ADMIN-web"),
    [int]$Port = 8002
)

$ErrorActionPreference = "Stop"
Set-Location $AdminPath
& .\.venv\Scripts\python -m uvicorn backend.main:app --host 127.0.0.1 --port $Port
