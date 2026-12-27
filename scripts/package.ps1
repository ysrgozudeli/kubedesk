<#
.SYNOPSIS
    Build a native KubeDesk package with jpackage.

.DESCRIPTION
    Produces a self-contained app that bundles its own Java runtime (no JRE needed on the
    target machine). Default output is an "app-image" (a folder you can zip and share),
    which needs no extra tooling. Pass -Type msi or -Type exe to build a Windows installer
    (requires the WiX Toolset v3 on PATH: https://wixtoolset.org/).

.EXAMPLE
    ./scripts/package.ps1                 # app-image  -> dist\KubeDesk\KubeDesk.exe
    ./scripts/package.ps1 -Zip            # portable    -> dist\KubeDesk-<ver>-windows-portable.zip
    ./scripts/package.ps1 -Type msi       # installer  -> dist\KubeDesk-<ver>-windows.msi
#>
param(
    [ValidateSet("app-image", "msi", "exe")]
    [string]$Type = "app-image",
    [string]$AppVersion = "0.1.0",
    # With an app-image build, also produce a portable .zip (no install, no admin, bundles its own
    # JRE) — handy for locked-down machines (e.g. a VDI) where you can't run an installer.
    [switch]$Zip
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$jpackage = Join-Path $env:JAVA_HOME "bin\jpackage.exe"
if (-not (Test-Path $jpackage)) { throw "jpackage not found at $jpackage (need a JDK 17+ in JAVA_HOME)." }

Write-Host "==> Building fat jar (mvn package)..." -ForegroundColor Cyan
mvn -q package
if ($LASTEXITCODE -ne 0) { throw "Maven build failed." }

Write-Host "==> Staging jar..." -ForegroundColor Cyan
Remove-Item -Recurse -Force staging, dist -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force staging | Out-Null
Copy-Item target\kubedesk.jar staging\
# This platform's pty4j native files (the kubectl console's Terminal mode), trimmed by the pom's os-* profile.
if (Test-Path target\native) { Copy-Item -Recurse target\native staging\ }

$jpArgs = @(
    "--type", $Type,
    "--name", "KubeDesk",
    "--app-version", $AppVersion,
    "--input", "staging",
    "--main-jar", "kubedesk.jar",
    "--main-class", "com.kubedesk.Launcher",
    "--dest", "dist",
    "--vendor", "KubeDesk",
    "--description", "Lightweight Kubernetes desktop client"
)

# Use a custom icon if one is provided.
$icon = "src\main\resources\icons\kubedesk.ico"
if (Test-Path $icon) { $jpArgs += @("--icon", $icon) }

# Installer-only niceties: Start-menu entry, desktop shortcut, install-dir chooser.
# A FIXED upgrade UUID is essential: it lets each new .msi UPGRADE the previous install (replacing it)
# instead of installing side-by-side — which is what makes in-app auto-update actually work.
if ($Type -ne "app-image") {
    $jpArgs += @("--win-shortcut", "--win-menu", "--win-dir-chooser", "--win-per-user-install",
                 "--win-upgrade-uuid", "8b3f6d2a-1c4e-4a9b-9f7d-2e5a6c8b1d40")
}

Write-Host "==> Running jpackage ($Type)..." -ForegroundColor Cyan
& $jpackage @jpArgs
if ($LASTEXITCODE -ne 0) { throw "jpackage failed (for msi/exe make sure WiX v3 is on PATH)." }

# jpackage names the installer "KubeDesk-<ver>.msi" with no platform hint — rename to include
# "windows" so the GitHub Release asset is self-describing (like the portable zip already is).
if ($Type -eq "msi") {
    $produced = "dist\KubeDesk-$AppVersion.msi"
    $renamed  = "dist\KubeDesk-$AppVersion-windows.msi"
    if (Test-Path $produced) {
        Move-Item -Force $produced $renamed
        Write-Host "==> Renamed -> $renamed" -ForegroundColor Cyan
    }
}

# Portable zip: bundle the self-contained app-image folder so it can be unzipped and run anywhere
# (no installer, no admin rights, no Java on the target machine).
if ($Zip) {
    if ($Type -ne "app-image") {
        Write-Warning "-Zip only applies to an app-image build; skipping (Type is $Type)."
    } else {
        $zipPath = "dist\KubeDesk-$AppVersion-windows-portable.zip"
        Write-Host "==> Zipping portable app-image -> $zipPath" -ForegroundColor Cyan
        Remove-Item -Force $zipPath -ErrorAction SilentlyContinue
        Compress-Archive -Path "dist\KubeDesk" -DestinationPath $zipPath
    }
}

Write-Host "==> Done. Output in dist\" -ForegroundColor Green
Get-ChildItem dist | Select-Object Name, Length
