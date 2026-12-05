<#
.SYNOPSIS
    Diagnostico del contrato de lanzamiento BYNEX -> RetroArch (solo lectura por
    defecto) para el Xiaomi Redmi 10 `selene`.

.DESCRIPTION
    Comprueba, sin root y sin modificar el dispositivo:
      - paquete y version de RetroArch instalado (com.retroarch,
        com.retroarch.aarch64, com.retroarch.ra32);
      - que exista la actividad oficial
        com.retroarch.browser.retroactivity.RetroActivityFuture;
      - la forma de las rutas ROM y LIBRETRO (absolutas, .so, sin /data/data/);
      - si la carpeta de nucleos es legible desde adb shell (normalmente no lo
        es: es almacenamiento privado de otra app);
      - con -LaunchTest, captura el logcat de RetroArch tras lanzar el juego.

    Genera:
      diagnostics/retroarch-report.md    (legible)
      diagnostics/retroarch-report.json  (estructurado)

    No instala, no desinstala, no escribe ajustes de MIUI ni usa root. El
    lanzamiento de prueba solo ocurre si se pide explicitamente con -LaunchTest.

.PARAMETER RomPath
    Ruta absoluta de la ROM en el dispositivo, p. ej.
    /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes

.PARAMETER CorePath
    Ruta absoluta del nucleo. Por defecto, la forma aceptada por RetroArch
    1.22.2: /data/user/0/<paquete>/cores/fceumm_libretro_android.so

.PARAMETER Package
    Paquete de RetroArch a diagnosticar. Por defecto se detecta.

.PARAMETER Serial
    Numero de serie de ADB si hay varios dispositivos. No se guarda en el informe.

.PARAMETER LaunchTest
    Lanza la ROM en RetroArch y recoge 8 s de logcat. Requiere autorizacion del
    propietario del dispositivo.

.PARAMETER OutputDir
    Carpeta de salida. Por defecto: <repo>/diagnostics.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-retroarch.ps1 `
      -RomPath /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes

.EXAMPLE
    .\scripts\diagnose-retroarch.ps1 -RomPath /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes -LaunchTest
#>

[CmdletBinding()]
param(
    [string]$RomPath = '',
    [string]$CorePath = '',
    [string]$Package = '',
    [string]$Serial = '',
    [switch]$LaunchTest,
    [string]$OutputDir = ''
)

$ErrorActionPreference = 'Continue'

$ScriptRoot = $PSScriptRoot
if (-not $ScriptRoot) { $ScriptRoot = Split-Path -Parent $MyInvocation.MyCommand.Path }
if (-not $OutputDir) { $OutputDir = Join-Path (Split-Path -Parent $ScriptRoot) 'diagnostics' }

$ScriptVersion = '1.0.0'
$Activity = 'com.retroarch.browser.retroactivity.RetroActivityFuture'
$Candidates = @('com.retroarch', 'com.retroarch.aarch64', 'com.retroarch.ra32')

if (-not (Get-Command adb -ErrorAction SilentlyContinue)) {
    throw 'adb no esta en PATH. Instala Android platform-tools y vuelve a intentarlo.'
}

function Invoke-Adb {
    param([string[]]$Arguments)
    $full = @()
    if ($Serial) { $full += @('-s', $Serial) }
    $full += $Arguments
    $output = & adb @full 2>&1
    [pscustomobject]@{
        ExitCode = $LASTEXITCODE
        Output   = ($output | Out-String).Trim()
    }
}

# ---------------------------------------------------------------- dispositivo

$devices = (Invoke-Adb -Arguments @('devices')).Output
if ($devices -notmatch 'device\s*$') {
    throw 'No hay dispositivo ADB autorizado. Conecta el Redmi 10 y autoriza la depuracion USB.'
}

$model    = (Invoke-Adb -Arguments @('shell', 'getprop', 'ro.product.model')).Output
$device   = (Invoke-Adb -Arguments @('shell', 'getprop', 'ro.product.device')).Output
$android  = (Invoke-Adb -Arguments @('shell', 'getprop', 'ro.build.version.release')).Output
$sdk      = (Invoke-Adb -Arguments @('shell', 'getprop', 'ro.build.version.sdk')).Output
$abi      = (Invoke-Adb -Arguments @('shell', 'getprop', 'ro.product.cpu.abi')).Output

# ------------------------------------------------------------------- paquete

function Get-RetroArchPackage {
    param([string]$Name)
    $info = Invoke-Adb -Arguments @('shell', 'dumpsys', 'package', $Name)
    if ($info.ExitCode -ne 0 -or $info.Output -match 'Unable to find package') { return $null }
    $versionName = ''
    $versionCode = ''
    foreach ($line in ($info.Output -split "`n")) {
        if (-not $versionName -and $line -match 'versionName=(\S+)') { $versionName = $Matches[1] }
        if (-not $versionCode -and $line -match 'versionCode=(\d+)') { $versionCode = $Matches[1] }
    }
    [pscustomobject]@{
        packageName = $Name
        versionName = $versionName
        versionCode = $versionCode
    }
}

$installed = @()
foreach ($candidate in $Candidates) {
    $found = Get-RetroArchPackage -Name $candidate
    if ($found) { $installed += $found }
}

if (-not $Package) {
    if ($installed.Count -gt 0) { $Package = $installed[0].packageName }
    else { $Package = $Candidates[0] }
}

if (-not $CorePath) {
    $CorePath = "/data/user/0/$Package/cores/fceumm_libretro_android.so"
}

$checks = New-Object System.Collections.Generic.List[object]
function Add-Check {
    param([string]$Id, [string]$Status, [string]$Detail)
    $checks.Add([pscustomobject]@{ id = $Id; status = $Status; detail = $Detail })
}

Add-Check 'retroarch_installed' $(if ($installed.Count -gt 0) { 'ok' } else { 'fail' }) `
    (($installed | ForEach-Object { "$($_.packageName) $($_.versionName)" }) -join ', ')

# ---------------------------------------------------------------- componente

$resolve = Invoke-Adb -Arguments @('shell', 'cmd', 'package', 'resolve-activity', '--brief', '-n', "$Package/$Activity")
# `resolve-activity` abrevia el paquete (`com.retroarch/.browser...`),
# asi que no se puede comparar con el nombre completo de la actividad.
$activityOk = ($resolve.ExitCode -eq 0) -and
    (($resolve.Output -join ' ') -match [regex]::Escape("$Package/")) -and
    (($resolve.Output -join ' ') -match 'RetroActivityFuture')
Add-Check 'activity_exported' $(if ($activityOk) { 'ok' } else { 'fail' }) $resolve.Output

# ------------------------------------------------------------ rutas del intent

$coreOk = $CorePath.StartsWith('/') -and $CorePath.EndsWith('_libretro_android.so')
Add-Check 'core_path_absolute' $(if ($coreOk) { 'ok' } else { 'fail' }) $CorePath

$coreBadPrefix = $CorePath.StartsWith('/data/data/')
Add-Check 'core_path_not_data_data' $(if ($coreBadPrefix) { 'fail' } else { 'ok' }) `
    $(if ($coreBadPrefix) { 'RetroArch 1.22.2 rechaza /data/data/; usar /data/user/0/' } else { 'correcto' })

$romOk = $RomPath -and $RomPath.StartsWith('/')
Add-Check 'rom_path_absolute' $(if ($romOk) { 'ok' } else { 'warn' }) $(if ($RomPath) { $RomPath } else { 'no indicada' })

if ($RomPath) {
    $romListing = Invoke-Adb -Arguments @('shell', 'ls', '-l', $RomPath)
    Add-Check 'rom_exists' $(if ($romListing.ExitCode -eq 0) { 'ok' } else { 'fail' }) $romListing.Output
}

# -------------------------------------------------------- acceso a nucleos

# Ruta del dispositivo: Split-Path convertiria a separadores de Windows.
$lastSlash = $CorePath.LastIndexOf('/')
$coresDir = if ($lastSlash -gt 0) { $CorePath.Substring(0, $lastSlash) } else { $CorePath }
$shellCores = Invoke-Adb -Arguments @('shell', 'ls', '-l', $coresDir)
$coresAccessible = ($shellCores.ExitCode -eq 0)
Add-Check 'cores_dir_readable_by_shell' $(if ($coresAccessible) { 'ok' } else { 'info' }) `
    $(if ($coresAccessible) { $shellCores.Output } else { 'Almacenamiento privado de RetroArch: no legible sin root (esperado)' })

$runAs = Invoke-Adb -Arguments @('shell', 'run-as', $Package, 'ls', '-l', 'cores')
$runAsOk = ($runAs.ExitCode -eq 0)
Add-Check 'cores_dir_readable_by_run_as' $(if ($runAsOk) { 'ok' } else { 'info' }) `
    $(if ($runAsOk) { $runAs.Output } else { 'run-as no disponible (build no depurable): no se puede verificar sin root' })

$fceummListed = $runAsOk -and ($runAs.Output -match 'fceumm_libretro_android\.so')
Add-Check 'fceumm_installed' $(if ($fceummListed) { 'ok' } elseif ($runAsOk) { 'fail' } else { 'info' }) `
    $(if ($runAsOk) { if ($fceummListed) { 'presente' } else { 'NO presente' } } else { 'no verificable desde ADB' })

# ------------------------------------------------------------- prueba lanzada

$launchResult = [pscustomobject]@{
    requested   = [bool]$LaunchTest
    intentSent  = $false
    topActivity = ''
    findings    = @()
}

if ($LaunchTest) {
    if (-not $RomPath) { throw '-LaunchTest requiere -RomPath.' }

    Invoke-Adb -Arguments @('logcat', '-c') | Out-Null
    $startArgs = @(
        'shell', 'am', 'start', '-W', '-n', "$Package/$Activity",
        '-e', 'ROM', $RomPath,
        '-e', 'LIBRETRO', $CorePath
    )
    $start = Invoke-Adb -Arguments $startArgs
    $launchResult.intentSent = ($start.ExitCode -eq 0) -and ($start.Output -match 'Status: ok')
    Add-Check 'intent_delivered' $(if ($launchResult.intentSent) { 'ok' } else { 'fail' }) $start.Output

    Start-Sleep -Seconds 8

    $top = Invoke-Adb -Arguments @('shell', 'dumpsys', 'activity', 'activities')
    $topLine = (($top.Output -join "`n") -split "`n") |
        Where-Object { $_ -match 'mResumedActivity|topResumedActivity' } |
        Select-Object -First 1
    $launchResult.topActivity = ("$topLine").Trim()
    Add-Check 'retroarch_in_foreground' $(if ($launchResult.topActivity -match [regex]::Escape($Package)) { 'ok' } else { 'warn' }) $launchResult.topActivity

    $log = Invoke-Adb -Arguments @('logcat', '-d', '-s', 'RetroArch:*')
    $logLines = @($log.Output | Where-Object { $_ -and $_ -notmatch '^---------' })
    $findings = @()
    if ($logLines.Count -eq 0) {
        $findings += 'Sin lineas RetroArch en el logcat: no se puede afirmar que el nucleo o el contenido cargaran.'
    }
    if ($log.Output -match 'is not a file, core name or directory') {
        $findings += 'RetroArch descarto LIBRETRO: no es una ruta absoluta valida (pantalla negra).'
    }
    if ($log.Output -match 'Failed to open libretro core|Failed to load libretro core') {
        $findings += 'RetroArch no pudo abrir el nucleo indicado (ruta inexistente o no permitida).'
    }
    if ($log.Output -match 'No content, starting dummy core') {
        $findings += 'RetroArch arranco sin contenido (dummy core): el juego no se ejecuto.'
    }
    if ($log.Output -match 'not found in the app.s own folders') {
        $findings += 'Ruta de nucleo fuera de las carpetas permitidas por RetroArch (usar /data/user/0/).'
    }
    if ($log.Output -match 'Content loading skipped') {
        $findings += 'Carga de contenido omitida por RetroArch.'
    }
    $launchResult.findings = $findings
    Add-Check 'core_loaded' $(if ($findings.Count -eq 0) { 'info' } else { 'fail' }) ($findings -join ' | ')

    $logTail = ($logLines | Select-Object -Last 40) -join "`n"
    if (-not $logTail) { $logTail = '(sin lineas RetroArch en el logcat)' }
    if ($logLines.Count -eq 0) {
        Add-Check 'retroarch_logcat' 'warn' 'sin lineas RetroArch: no se puede verificar la carga del nucleo'
    }
} else {
    $logTail = 'No se ejecuto -LaunchTest: no se lanzo ningun juego.'
}

# ------------------------------------------------------------------ informe

if (-not (Test-Path $OutputDir)) { New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null }

$report = [ordered]@{
    scriptVersion = $ScriptVersion
    generatedAt   = (Get-Date).ToString('o')
    device        = [ordered]@{
        model           = $model.Trim()
        codename        = $device.Trim()
        android         = $android.Trim()
        sdk             = $sdk.Trim()
        abi             = $abi.Trim()
    }
    contract      = [ordered]@{
        activity   = $Activity
        package    = $Package
        romPath    = $RomPath
        corePath   = $CorePath
        extras     = @('ROM', 'LIBRETRO')
    }
    emulators     = @($installed)
    # `@($checks)` sobre un List[object] lanza "Los tipos de argumentos no
    # coinciden" dentro de [ordered]@{} en PowerShell 5.1. ToArray() es seguro.
    checks        = $checks.ToArray()
    launchTest    = $launchResult
    notes         = @(
        'Diagnostico de solo lectura salvo -LaunchTest, que requiere autorizacion.',
        'No se registran datos personales ni el numero de serie.',
        'Un Intent entregado no demuestra que el juego se ejecute: revisar core_loaded.'
    )
}

$jsonPath = Join-Path $OutputDir 'retroarch-report.json'
$report | ConvertTo-Json -Depth 6 | Set-Content -Path $jsonPath -Encoding UTF8

$md = New-Object System.Text.StringBuilder
[void]$md.AppendLine('# Diagnostico de integracion BYNEX -> RetroArch')
[void]$md.AppendLine()
[void]$md.AppendLine("Generado: $($report.generatedAt)  ")
[void]$md.AppendLine("Modelo: $($model.Trim()) ($($device.Trim())) - Android $($android.Trim()) SDK $($sdk.Trim()) - $($abi.Trim())")
[void]$md.AppendLine()
[void]$md.AppendLine('## Contrato usado')
[void]$md.AppendLine()
[void]$md.AppendLine('```')
[void]$md.AppendLine("am start -n $Package/$Activity ``")
[void]$md.AppendLine("  -e ROM `"$RomPath`" ``")
[void]$md.AppendLine("  -e LIBRETRO `"$CorePath`"")
[void]$md.AppendLine('```')
[void]$md.AppendLine()
[void]$md.AppendLine('## Comprobaciones')
[void]$md.AppendLine()
[void]$md.AppendLine('| Comprobacion | Estado | Detalle |')
[void]$md.AppendLine('|---|---|---|')
foreach ($check in $checks) {
    $detail = ("$($check.detail)" -replace '\|', '/') -replace "`r?`n", ' '
    [void]$md.AppendLine("| $($check.id) | $($check.status) | $detail |")
}
[void]$md.AppendLine()
[void]$md.AppendLine('## Prueba de lanzamiento')
[void]$md.AppendLine()
[void]$md.AppendLine("- Solicitada: $($launchResult.requested)")
[void]$md.AppendLine("- Intent entregado: $($launchResult.intentSent)")
[void]$md.AppendLine("- Actividad en primer plano: $($launchResult.topActivity)")
if ($launchResult.findings.Count -gt 0) {
    foreach ($finding in $launchResult.findings) { [void]$md.AppendLine("- Hallazgo: $finding") }
} else {
    [void]$md.AppendLine('- Sin hallazgos de error en el logcat filtrado.')
}
[void]$md.AppendLine()
[void]$md.AppendLine('## Logcat (RetroArch, ultimas lineas)')
[void]$md.AppendLine()
[void]$md.AppendLine('```')
[void]$md.AppendLine($logTail)
[void]$md.AppendLine('```')

$mdPath = Join-Path $OutputDir 'retroarch-report.md'
$md.ToString() | Set-Content -Path $mdPath -Encoding UTF8

Write-Host ''
Write-Host "Informe: $mdPath"
Write-Host "JSON:    $jsonPath"
$failures = @($checks | Where-Object { $_.status -eq 'fail' })
if ($failures.Count -gt 0) {
    Write-Host "$($failures.Count) comprobacion(es) con estado fail. Revisar el informe."
    exit 2
}
exit 0
