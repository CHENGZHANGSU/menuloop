# ============================================================================
# MenuLoop local end-to-end verification
#
# Usage (from project root):
#   powershell -NoProfile -ExecutionPolicy Bypass -File .\verify-login.ps1
#
# Steps:
#   1. Frontend static verification (no server needed)
#   2. Backend unit tests
#   3. Start backend and verify login API over real HTTP
#
# Windows blocks .ps1 by default, hence -ExecutionPolicy Bypass.
# NOTE: this file is intentionally ASCII-only so Windows PowerShell 5.1
# (which reads BOM-less files as the legacy code page) parses it correctly.
# ============================================================================

$ErrorActionPreference = 'Continue'

$root     = "C:\Users\15014\Desktop\menuloop"
$node     = "C:\Users\15014\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\node\bin\node.exe"
$javaHome = "C:\Users\15014\.jdks\temurin-17"
$mvn      = "C:\Users\15014\.m2\wrapper\dists\apache-maven-3.10.1-bin\l3c9c5m756qjme56n7k20cfnr\apache-maven-3.10.1\bin\mvn.cmd"
$base     = "http://localhost:8088"

$script:pass  = 0
$script:fail  = 0
$script:token = $null

function Check {
    param([string]$Label, [scriptblock]$Test)
    try {
        $r = & $Test
        if ($r) {
            Write-Host ("  PASS  " + $Label) -ForegroundColor Green
            $script:pass++
        } else {
            Write-Host ("  FAIL  " + $Label) -ForegroundColor Red
            $script:fail++
        }
    } catch {
        Write-Host ("  FAIL  " + $Label + " -> " + $_.Exception.Message) -ForegroundColor Red
        $script:fail++
    }
}

# ---------------------------------------------------------------------------
Write-Host ""
Write-Host "=== 1) Frontend static verification (no server) ===" -ForegroundColor Cyan
Push-Location (Join-Path $root "frontend")
& $node --import ../.buildcheck/register-loader.mjs ../.buildcheck/verify-imports.mjs | Out-Null
Write-Host ("  imports  exit=" + $LASTEXITCODE)
& $node --import ../.buildcheck/register-loader.mjs ../.buildcheck/verify-runtime.mjs | Out-Null
Write-Host ("  runtime  exit=" + $LASTEXITCODE)
& $node --import ../.buildcheck/register-loader.mjs ../.buildcheck/verify-boot.mjs | Out-Null
Write-Host ("  boot     exit=" + $LASTEXITCODE)
Pop-Location

# ---------------------------------------------------------------------------
Write-Host ""
Write-Host "=== 2) Backend unit tests ===" -ForegroundColor Cyan
$env:JAVA_HOME = $javaHome
Push-Location $root
& $mvn -s .m2-settings.xml -pl backend -am test "-Dskip.npm=true" "-Dskip.installnodenpm=true" | Out-Null
Write-Host ("  mvn test exit=" + $LASTEXITCODE)
Pop-Location

# ---------------------------------------------------------------------------
Write-Host ""
Write-Host "=== 3) Start backend and verify login ===" -ForegroundColor Cyan
$log    = Join-Path $root ".verify-server.log"
$errLog = Join-Path $root ".verify-server-err.log"

$proc = Start-Process -FilePath $mvn -ArgumentList @(
    "-s", ".m2-settings.xml", "-pl", "backend", "spring-boot:run",
    "-Dskip.npm=true", "-Dskip.installnodenpm=true"
) -PassThru -RedirectStandardOutput $log -RedirectStandardError $errLog -NoNewWindow

$ready = $false
for ($i = 0; $i -lt 60; $i++) {
    Start-Sleep -Seconds 2
    try {
        Invoke-RestMethod "$base/api/health" -TimeoutSec 3 | Out-Null
        $ready = $true
        break
    } catch { }
}

if (-not $ready) {
    Write-Host ("  Backend start timed out, see " + $log) -ForegroundColor Red
    $script:fail++
} else {
    Write-Host "  backend ready"
    Write-Host ""

    Check "GET /api/health returns code=0" {
        $r = Invoke-RestMethod "$base/api/health" -TimeoutSec 8
        $r.code -eq 0
    }

    Check "demo/Demo1234 login succeeds" {
        $body = '{"username":"demo","password":"Demo1234"}'
        $r = Invoke-RestMethod "$base/api/auth/login" -Method POST -Body $body -ContentType "application/json"
        $script:token = $r.data.token
        [bool]($r.code -eq 0 -and $r.data.token)
    }

    Check "login returns role=ADMIN and familyId" {
        $body = '{"username":"demo","password":"Demo1234"}'
        $r = Invoke-RestMethod "$base/api/auth/login" -Method POST -Body $body -ContentType "application/json"
        [bool]($r.data.user.role -eq 'ADMIN' -and $r.data.user.familyId)
    }

    Check "GET /auth/me with token succeeds" {
        $r = Invoke-RestMethod "$base/api/auth/me" -Headers @{ Authorization = "Bearer $script:token" }
        [bool]($r.code -eq 0 -and $r.data.user.username -eq 'demo')
    }

    Check "GET /auth/me without token -> HTTP 401 code=40101" {
        $ok = $false
        try {
            Invoke-RestMethod "$base/api/auth/me" -TimeoutSec 8 | Out-Null
        } catch {
            $status = $_.Exception.Response.StatusCode.value__
            $msg = [string]$_.ErrorDetails.Message
            $ok = ($status -eq 401) -and ($msg -match '40101')
        }
        $ok
    }

    Check "family member count is 3" {
        $r = Invoke-RestMethod "$base/api/families/members" -Headers @{ Authorization = "Bearer $script:token" }
        $r.data.items.Count -eq 3
    }

    Check "wrong password -> code=40102" {
        # Windows PowerShell 5.1 cannot read the body of a 401 response via
        # Invoke-RestMethod/WebRequest ($_.ErrorDetails.Message comes back empty).
        # Use curl so the assertion sees the real envelope.
        $out = & curl.exe -s -X POST "$base/api/auth/login" `
            -H "Content-Type: application/json" `
            -d '{\"username\":\"demo\",\"password\":\"WRONG\"}'
        [bool]($out -match '40102')
    }

    Check "demo/reset idempotent (same key twice -> same result)" {
        $h = @{ Authorization = "Bearer $script:token"; "Idempotency-Key" = "verify-script-001" }
        $a = Invoke-RestMethod "$base/api/demo/reset" -Method POST -Headers $h -Body '{}' -ContentType "application/json"
        $b = Invoke-RestMethod "$base/api/demo/reset" -Method POST -Headers $h -Body '{}' -ContentType "application/json"
        ($a | ConvertTo-Json -Compress) -eq ($b | ConvertTo-Json -Compress)
    }

    Check "token still valid after reset (userId unchanged)" {
        $r = Invoke-RestMethod "$base/api/auth/me" -Headers @{ Authorization = "Bearer $script:token" }
        $r.code -eq 0
    }

    Check "all three demo accounts can log in" {
        $ok = 0
        foreach ($u in @('demo', 'demo_member1', 'demo_member2')) {
            try {
                $body = (@{ username = $u; password = 'Demo1234' } | ConvertTo-Json)
                $x = Invoke-RestMethod "$base/api/auth/login" -Method POST -Body $body -ContentType "application/json"
                if ($x.code -eq 0) { $ok++ }
            } catch { }
        }
        $ok -eq 3
    }
}

# ---------------------------------------------------------------------------
Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue
Get-Process -Name java -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
Remove-Item $log, $errLog -ErrorAction SilentlyContinue

Write-Host ""
Write-Host "=== Summary ===" -ForegroundColor Cyan
Write-Host ("  passed " + $script:pass + " / failed " + $script:fail)
if ($script:fail -eq 0) {
    Write-Host "  LOGIN CHAIN VERIFIED" -ForegroundColor Green
} else {
    Write-Host "  SOME CHECKS FAILED (see above)" -ForegroundColor Red
}
