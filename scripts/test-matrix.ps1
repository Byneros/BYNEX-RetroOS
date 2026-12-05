<#
.SYNOPSIS
    Matriz de pruebas por sistema para BYNEX Retro en el Redmi 10 `selene`.

.DESCRIPTION
    Recorre NES, SNES, GB, GBA, Mega Drive y PlayStation; localiza la primera
    ROM de cada carpeta en el dispositivo, compone la ruta absoluta del nucleo
    recomendado y, con -Execute, lanza RetroArch con ROM + LIBRETRO, espera y
    recoge el logcat.

    Sin -Execute no lanza nada: solo lista lo que haria (modo seguro).
    No usa root, no instala, no desinstala y no cambia ajustes del dispositivo.

.PARAMETER RomRoot
    Raiz de ROMs en el dispositivo. Por defecto /storage/emulated/0/BYNEX/ROMs

.PARAMETER CoresDir
    Carpeta de nucleos. Por defecto /data/user/0/<paquete>/cores

.PARAMETER Package
    Paquete de RetroArch. Por defecto se detecta entre los tres oficiales.

.PARAMETER Systems
    Subconjunto de sistemas. Por defecto todos.

.PARAMETER Execute
    Lanza realmente cada ROM. Requiere autorizacion del propietario.

.PARAMETER WaitSeconds
    Espera tras lanzar antes de leer el estado y el logcat. Por defecto 10.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\test-matrix.ps1

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\test-matrix.ps1 -Execute -Systems NES,SNES
#>

[CmdletBinding()]
param(
    [string]$RomRoot = '/storage/emulated/0/BYNEX/ROMs',
    [string]$CoresDir = '',
    [string]$Package = '',
    [string[]]$Systems = @('NES', 'SNES', 'GB', 'GBA', 'MEGADRIVE', 'PSX'),
    [switch]$Execute,
    [int]$WaitSeconds = 10,
    [string]$OutputDir = ''
)

$ErrorActionPreference = 'Continue'

$ScriptRoot = $PSScriptRoot
if (-not $ScriptRoot) { $ScriptRoot = Split-Path -Parent $MyInvocation.MyCommand.Path }
if (-not $OutputDir) { $OutputDir = Join-Path (Split-Path -Parent $ScriptRoot) 'diagnostics' }

$Activity   = 'com.retroarch.browser.retroactivity.RetroActivityFuture'
$Candidates = @('com.retroarch', 'com.retroarch.aarch64', 'com.retroarch.ra32')

# Sistema -> carpeta, extensiones y nucleo recomendado
$Matrix = [ordered]@{
    NES       = @{ folder = 'nes';       core = 'fceumm_libretro_android.so';           ext = @('nes', 'unf', 'unif') }
    SNES      = @{ folder = 'snes';      core = 'snes9x_libretro_android.so';           ext = @('sfc', 'smc') }
    GB        = @{ folder = 'gb';        core = 'gambatte_libretro_android.so';         ext = @('gb', 'gbc') }
    GBA       = @{ folder = 'gba';       core = 'mgba_libretro_android.so';             ext = @('gba') }
    MEGADRIVE = @{ folder = 'megadrive'; core = 'genesis_plus_gx_libretro_android.so';  ext = @('md', 'gen', 'smd', 'bin') }
    PSX       = @{ folder = 'psx';       core = 'pcsx_rearmed_libretro_android.so';     ext = @('cue', 'chd', 'pbp', 'm3u') }
}

if (-not (Get-Command adb -ErrorAction SilentlyContinue)) {
    throw 'adb no esta en PATH. Instala Android platform-tools.'
}

function Invoke-Adb {
    param([string[]]$Arguments)
    $output = & adb @Arguments 2>&1
    [pscustomobject]@{ ExitCode = $LASTEXITCODE; Output = ($output | Out-String).Trim() }
}

$devices = (Invoke-Adb -Arguments @('devices')).Output
if ($devices -notmatch 'device\s*$') {
    throw 'No hay dispositivo ADB autorizado. Conecta el Redmi 10 y autoriza la depuracion USB.'
}

if (-not $Package) {
    foreach ($candidate in $Candidates) {
        $info = Invoke-Adb -Arguments @('shell', 'dumpsys', 'package', $candidate)
        if ($info.Output -notmatch 'Unable to find package') { $Package = $candidate; break }
    }
    if (-not $Package) { throw 'RetroArch no esta instalado en el dispositivo.' }
}
if (-not $CoresDir) { $CoresDir = "/data/user/0/$Package/cores" }

Write-Host "Paquete RetroArch : $Package"
Write-Host "Carpeta de nucleos: $CoresDir"
Write-Host "Raiz de ROMs      : $RomRoot"
Write-Host "Modo              : $(if ($Execute) { 'EJECUTAR (lanza juegos)' } else { 'listado (no lanza nada)' })"
Write-Host ''

$results = @()

foreach ($system in $Systems) {
    if (-not $Matrix.Contains($system)) {
        Write-Host "Sistema desconocido: $system (se omite)"
        continue
    }
    $entry = $Matrix[$system]
    $folderPath = "$RomRoot/$($entry.folder)"
    $listing = Invoke-Adb -Arguments @('shell', 'ls', $folderPath)
    $rom = ''
    if ($listing.ExitCode -eq 0) {
        $extensionPattern = '\.(' + (($entry.ext | ForEach-Object { [regex]::Escape($_) }) -join '|') + ')$'
        $rom = ($listing.Output -split "`n" |
            ForEach-Object { $_.Trim() } |
            Where-Object { $_ -and $_ -match $extensionPattern } |
            Sort-Object |
            Select-Object -First 1)
    }
    $romPath = if ($rom) { "$folderPath/$rom" } else { '' }
    $corePath = "$($CoresDir.TrimEnd('/'))/$($entry.core)"

    $record = [ordered]@{
        system      = $system
        folder      = $folderPath
        rom         = $romPath
        core        = $corePath
        intentSent  = $false
        topActivity = ''
        findings    = @()
    }

    if (-not $romPath) {
        Write-Host ("{0,-9} sin ROM en {1}" -f $system, $folderPath)
        $record.findings = @('sin ROM de prueba en la carpeta')
        $results += [pscustomobject]$record
        continue
    }

    Write-Host ("{0,-9} {1}" -f $system, $rom)

    if ($Execute) {
        Invoke-Adb -Arguments @('logcat', '-c') | Out-Null
        $start = Invoke-Adb -Arguments @(
            'shell', 'am', 'start', '-W', '-n', "$Package/$Activity",
            '-e', 'ROM', $romPath,
            '-e', 'LIBRETRO', $corePath
        )
        $record.intentSent = ($start.ExitCode -eq 0) -and ($start.Output -match 'Status: ok')
        Start-Sleep -Seconds $WaitSeconds

        $top = Invoke-Adb -Arguments @('shell', 'dumpsys', 'activity', 'activities')
        $topLine = ($top.Output -split "`n") |
            Where-Object { $_ -match 'mResumedActivity|topResumedActivity' } |
            Select-Object -First 1
        $record.topActivity = ("$topLine").Trim()

        $log = Invoke-Adb -Arguments @('logcat', '-d', '-s', 'RetroArch:*')
        $findings = @()
        if (-not $record.intentSent) { $findings += 'el Intent no se entrego' }
        if ($log.Output -match 'is not a file, core name or directory') {
            $findings += 'LIBRETRO descartado (no es ruta absoluta)'
        }
        if ($log.Output -match 'Failed to open libretro core|Failed to load libretro core') {
            $findings += 'no se pudo abrir el nucleo (ausente o no permitido)'
        }
        if ($log.Output -match 'No content, starting dummy core') {
            $findings += 'arranco sin contenido (dummy core)'
        }
        if ($log.Output -match 'not found in the app.s own folders') {
            $findings += 'ruta de nucleo fuera de las carpetas permitidas'
        }
        if ($record.topActivity -and $record.topActivity -notmatch [regex]::Escape($Package)) {
            $findings += 'RetroArch no esta en primer plano'
        }
        $record.findings = $findings
        Write-Host ("          intent={0} hallazgos={1}" -f $record.intentSent, $(if ($findings.Count) { $findings -join '; ' } else { 'ninguno' }))
    }

    $results += [pscustomobject]$record
}

if (-not (Test-Path $OutputDir)) { New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null }

$report = [ordered]@{
    generatedAt = (Get-Date).ToString('o')
    executed    = [bool]$Execute
    package     = $Package
    coresDir    = $CoresDir
    romRoot     = $RomRoot
    results     = @($results)
    note        = 'imagen, sonido, controles y regreso se validan a mano y no se registran aqui'
}
$report | ConvertTo-Json -Depth 5 | Set-Content -Path (Join-Path $OutputDir 'system-matrix-report.json') -Encoding UTF8

$md = New-Object System.Text.StringBuilder
[void]$md.AppendLine('# Matriz de pruebas por sistema - resultado de ejecucion')
[void]$md.AppendLine()
[void]$md.AppendLine("Generado: $($report.generatedAt)")
[void]$md.AppendLine("Modo: $(if ($Execute) { 'ejecucion real' } else { 'listado, sin lanzar' }) - Paquete: $Package")
[void]$md.AppendLine()
[void]$md.AppendLine('| Sistema | ROM | Nucleo | Intent | Primer plano | Hallazgos |')
[void]$md.AppendLine('|---|---|---|---|---|---|')
foreach ($result in $results) {
    $rom = if ($result.rom) { $result.rom } else { '-' }
    $top = if ($result.topActivity) { $result.topActivity } else { '-' }
    $findings = if ($result.findings.Count) { ($result.findings -join '; ') } else { 'ninguno' }
    [void]$md.AppendLine("| $($result.system) | $rom | $($result.core) | $($result.intentSent) | $top | $findings |")
}
[void]$md.AppendLine()
[void]$md.AppendLine('Imagen, sonido, controles y regreso a BYNEX: validacion manual, no incluida.')
$mdPath = Join-Path $OutputDir 'system-matrix-report.md'
$md.ToString() | Set-Content -Path $mdPath -Encoding UTF8

Write-Host ''
Write-Host "Informe: $mdPath"
if ($Execute) {
    $failed = @($results | Where-Object { $_.findings.Count -gt 0 })
    if ($failed.Count -gt 0) { exit 2 }
}
exit 0
