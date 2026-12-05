<#
.SYNOPSIS
    Diagnostico de la biblioteca de BYNEX Retro en el dispositivo ADB (solo lectura).

.DESCRIPTION
    Recoge la evidencia necesaria para explicar por que la biblioteca aparece
    vacia sin tocar el telefono:

      - dispositivo autorizado y paquete instalado (versionCode/versionName);
      - permiso MANAGE_EXTERNAL_STORAGE y su app-op;
      - existencia, tipo y contenido de la carpeta raiz de ROMs;
      - numero de archivos por carpeta de sistema;
      - preferencias guardadas (rom_root, scan_depth, system_filter,
        favorites_only) leidas con run-as, si el fabricante lo permite;
      - registro logcat con etiqueta BYNEX_SCAN, que es el que informa de lo
        que ve el proceso real de BYNEX (no el usuario shell de adb);
      - conclusion automatica a partir de esos registros.

    Genera:
      diagnostics/library-report.md    (legible)
      diagnostics/library-report.json  (estructurado)

    No usa root, no cambia permisos, no instala, no desinstala, no borra ni
    modifica ROMs ni preferencias. Con -LaunchApp abre la app para provocar un
    escaneo nuevo; sin ese modificador solo lee.

.PARAMETER Package
    Paquete del launcher. Por defecto org.bynex.retro.

.PARAMETER RomRoot
    Raiz de ROMs configurada en la app.

.PARAMETER RomFile
    ROM concreta a comprobar (por defecto Spacegulls). Solo se consulta tamano.

.PARAMETER Serial
    Numero de serie de ADB si hay varios dispositivos. No se escribe en el informe.

.PARAMETER LogLines
    Lineas maximas de logcat BYNEX_SCAN a incluir. Por defecto 200.

.PARAMETER LaunchApp
    Abre MainActivity para forzar un escaneo nuevo antes de leer logcat.

.PARAMETER OutputDir
    Carpeta de salida. Por defecto <repo>/diagnostics.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-library.ps1

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-library.ps1 -LaunchApp
#>

[CmdletBinding()]
param(
    [string]$Package = 'org.bynex.retro',
    [string]$RomRoot = '/storage/emulated/0/BYNEX/ROMs',
    [string]$RomFile = '/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes',
    [string]$Serial = '',
    [int]$LogLines = 200,
    [switch]$LaunchApp,
    [string]$OutputDir = ''
)

$ErrorActionPreference = 'Continue'

$ScriptRoot = $PSScriptRoot
if (-not $ScriptRoot) { $ScriptRoot = Split-Path -Parent $MyInvocation.MyCommand.Path }
$RepoRoot = Split-Path -Parent $ScriptRoot
if (-not $OutputDir) { $OutputDir = Join-Path $RepoRoot 'diagnostics' }

$ScriptVersion = '1.0.0'
$TAG = 'BYNEX_SCAN'
$SystemFolders = @('nes', 'snes', 'gb', 'gba', 'megadrive', 'psx', 'n64', 'nds', 'psp', 'dreamcast')

function Find-Adb {
    $candidates = @()
    if ($env:ANDROID_HOME) { $candidates += (Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe') }
    if ($env:ANDROID_SDK_ROOT) { $candidates += (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools/adb.exe') }
    $candidates += (Join-Path $RepoRoot '.tooling/android-sdk/platform-tools/adb.exe')
    $candidates += (Join-Path $RepoRoot 'tools/platform-tools/adb.exe')

    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }

    $command = Get-Command adb -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }

    throw 'No se encontro adb. Usa los platform-tools del proyecto o define ANDROID_HOME.'
}

$Adb = Find-Adb

# Argumentos comunes: si hay -Serial se fija el dispositivo.
$DeviceArgs = @()
if ($Serial) { $DeviceArgs = @('-s', $Serial) }

function Invoke-AdbRaw {
    param([string[]]$Arguments)
    $all = @($DeviceArgs + $Arguments)
    $output = & $Adb @all 2>&1
    $exit = $LASTEXITCODE
    [pscustomobject]@{
        Arguments = ($Arguments -join ' ')
        ExitCode  = $exit
        Output    = @($output | ForEach-Object { "$_" })
    }
}

function Get-Devices {
    $result = Invoke-AdbRaw @('devices', '-l')
    $ready = @($result.Output | Where-Object { $_ -match '^\S+\s+device(\s|$)' })
    [pscustomobject]@{
        Authorized = ($ready.Count -gt 0)
        Ready      = $ready
        Raw        = $result.Output
    }
}

function Read-Shell {
    param([string]$Command)
    $result = Invoke-AdbRaw @('shell', $Command)
    [pscustomobject]@{
        Command  = $Command
        ExitCode = $result.ExitCode
        Output   = $result.Output
        Ok       = ($result.ExitCode -eq 0)
    }
}

function ConvertFrom-ShellListing {
    # Convierte la salida de "ls -1" en nombres, descartando avisos de shell.
    param([string[]]$Lines)
    @($Lines |
        Where-Object { $_ -and $_ -notmatch '^(ls:|Permission denied|No such file)' } |
        ForEach-Object { $_.Trim() } |
        Where-Object { $_ -ne '' })
}

# Extensiones por carpeta, espejo de RetroSystem.kt. Se usan para contar
# "aceptadas" con la misma regla que la app; aceptar cualquier extension conocida
# en cualquier carpeta daria un recuento enganoso (p. ej. un .sfc dentro de gba/).
$SystemExtensions = @{
    nes       = @('.nes', '.unf', '.unif')
    snes      = @('.sfc', '.smc')
    gb        = @('.gb', '.gbc')
    gba       = @('.gba')
    megadrive = @('.md', '.gen', '.smd', '.bin')
    psx       = @('.cue', '.chd', '.pbp', '.m3u')
    n64       = @('.z64', '.n64', '.v64')
    nds       = @('.nds')
    psp       = @('.iso', '.cso', '.chd')
    dreamcast = @('.gdi', '.cdi', '.chd')
}

function Test-SystemRom {
    param([string]$Folder, [string]$Name)
    $extensions = $SystemExtensions[$Folder]
    if (-not $extensions) { return $false }
    $lower = $Name.ToLowerInvariant()
    foreach ($extension in $extensions) {
        if ($lower.EndsWith($extension)) { return $true }
    }
    return $false
}

$started = Get-Date
$devices = Get-Devices
$report = [ordered]@{
    script          = 'diagnose-library.ps1'
    scriptVersion   = $ScriptVersion
    generatedAt     = $started.ToString('o')
    package         = $Package
    romRoot         = $RomRoot
    romFile         = $RomFile
    device          = [ordered]@{
        authorized = $devices.Authorized
        ready      = $devices.Ready
    }
    adb             = $Adb
    installed       = $null
    permissions     = [ordered]@{}
    storage         = [ordered]@{}
    systemFolders   = [ordered]@{}
    preferences     = [ordered]@{}
    scanLog         = @()
    conclusion      = @()
    limitations     = @()
}

if (-not $devices.Authorized) {
    $report.conclusion += 'No hay dispositivo ADB autorizado: no se puede verificar la biblioteca.'
    $report.limitations += 'Conecta el telefono, activa Depuracion USB y autoriza la huella.'
    $devices.Raw | ForEach-Object { Write-Host $_ }
} else {
    # ---------------------------------------------------------- paquete
    $packageDump = Invoke-AdbRaw @('shell', "dumpsys package $Package")
    if ($packageDump.ExitCode -ne 0 -or ($packageDump.Output -join "`n") -match 'Unable to find package') {
        $report.conclusion += "El paquete $Package no esta instalado."
    } else {
        $versionName = ($packageDump.Output | Select-String -Pattern 'versionName=' | Select-Object -First 1)
        $versionCode = ($packageDump.Output | Select-String -Pattern 'versionCode=' | Select-Object -First 1)
        $codePath = ($packageDump.Output | Select-String -Pattern 'codePath=' | Select-Object -First 1)
        $report.installed = [ordered]@{
            versionName = if ($versionName) { $versionName.Line.Trim() } else { '' }
            versionCode = if ($versionCode) { $versionCode.Line.Trim() } else { '' }
            codePath    = if ($codePath) { $codePath.Line.Trim() } else { '' }
        }
    }

    # ---------------------------------------------------------- permisos
    $manifestPermission = ($packageDump.Output | Select-String -Pattern 'MANAGE_EXTERNAL_STORAGE')
    $appopPackage = Invoke-AdbRaw @('shell', "appops get $Package MANAGE_EXTERNAL_STORAGE")
    $appopUid = Invoke-AdbRaw @('shell', "appops get $Package android:manage_external_storage")
    $storageManager = Read-Shell "dumpsys package $Package | grep -i -m1 'MANAGE_EXTERNAL_STORAGE'"

    $report.permissions = [ordered]@{
        declaredInManifest = ($manifestPermission.Count -gt 0)
        appopsPackage      = $appopPackage.Output
        appopsPackageExit  = $appopPackage.ExitCode
        appopsAlternate    = $appopUid.Output
        grepManage         = $storageManager.Output
    }

    # ---------------------------------------------------------- almacenamiento
    $rootExists = Read-Shell "ls -ld '$RomRoot'"
    $rootListing = Read-Shell "ls -1 '$RomRoot'"
    $rootCanonical = Read-Shell "readlink -f '$RomRoot'"
    $romStat = Read-Shell "stat -c '%s %n' '$RomFile'"
    $free = Read-Shell "df -h /storage/emulated/0"

    $rootEntries = ConvertFrom-ShellListing $rootListing.Output
    $romSizeMatch = [regex]::Match(($romStat.Output -join ' '), '^(\d+)')
    $romSizeMatches = $false
    if ($romSizeMatch.Success) {
        $romSizeMatches = ([int64]$romSizeMatch.Groups[1].Value -eq 65552)
    }
    $report.storage = [ordered]@{
        rootExists      = ($rootExists.ExitCode -eq 0 -and ($rootExists.Output -join ' ') -notmatch 'No such file')
        rootListingExit = $rootListing.ExitCode
        rootEntries     = $rootEntries
        canonical       = ($rootCanonical.Output -join ' ').Trim()
        romStat         = ($romStat.Output -join ' ').Trim()
        romSizeMatches  = $romSizeMatches
        df              = $free.Output
        shellCanSeeRoot = ($rootListing.ExitCode -eq 0)
    }

    # ---------------------------------------------------------- sistemas
    $systemSummary = [ordered]@{}
    foreach ($folder in $SystemFolders) {
        $listing = Read-Shell "ls -1 '$RomRoot/$folder'"
        $names = ConvertFrom-ShellListing $listing.Output
        $accepted = @($names | Where-Object { Test-SystemRom $folder $_ })
        $systemSummary[$folder] = [ordered]@{
            exists   = ($listing.ExitCode -eq 0 -and ($listing.Output -join ' ') -notmatch 'No such file')
            entries  = $names.Count
            accepted = $accepted.Count
            rejected = @($names | Where-Object { -not (Test-SystemRom $folder $_) })
            names    = @($names | Select-Object -First 50)
        }
    }
    $report.systemFolders = $systemSummary

    # ---------------------------------------------------------- preferencias
    $prefsFile = "/data/data/$Package/shared_prefs/bynex_retro.xml"
    $prefs = Read-Shell "run-as $Package cat $prefsFile"
    if ($prefs.ExitCode -eq 0 -and ($prefs.Output -join "`n") -match '<map>') {
        function Get-PrefValue {
            param([string]$Name)
            $match = $prefs.Output | Select-String -Pattern ('name="' + [regex]::Escape($Name) + '"[^>]*>([^<]*)<') | Select-Object -First 1
            if ($match) { return $match.Matches[0].Groups[1].Value }
            return $null
        }
        $report.preferences = [ordered]@{
            readable      = $true
            romRoot       = Get-PrefValue 'rom_root'
            scanDepth     = Get-PrefValue 'scan_depth'
            systemFilter  = Get-PrefValue 'system_filter'
            favoritesOnly = Get-PrefValue 'favorites_only'
            sortOrder     = Get-PrefValue 'sort_order'
            raw           = ($prefs.Output | Select-Object -First 80)
        }
    } else {
        $report.preferences = [ordered]@{
            readable = $false
            error    = ($prefs.Output -join ' ')
        }
        $report.limitations += 'run-as no pudo leer las preferencias: no demuestra nada sobre los permisos del proceso de la app.'
    }

    # ---------------------------------------------------------- logcat
    # Sin '-t': ese limite recorta el buffer completo ANTES de filtrar por
    # etiqueta y puede dejar fuera el SCAN_END real. Se filtra y luego se
    # recorta en PowerShell.
    $preLaunchLog = @((Invoke-AdbRaw @('logcat', '-d', '-s', "${TAG}:V", '*:S')).Output |
        Where-Object { $_ -match $TAG })

    if ($LaunchApp) {
        # Reinicia el proceso para que onResume no pueda saltarse el escaneo por
        # "sin cambios de ajustes": un informe de aceptacion necesita un
        # SCAN_START/SCAN_END frescos. force-stop no borra datos ni preferencias.
        & $Adb @($DeviceArgs + @('shell', 'am', 'force-stop', $Package)) | Out-Null
        Start-Sleep -Milliseconds 500
        Invoke-AdbRaw @('shell', 'am', 'start', '-n', "$Package/.MainActivity") | Out-Null
        Start-Sleep -Seconds 4
    }

    $logcat = Invoke-AdbRaw @('logcat', '-d', '-s', "${TAG}:V", '*:S')
    $allScanLines = @($logcat.Output | Where-Object { $_ -match $TAG })

    # Aislar la ultima ejecucion: desde el ultimo SCAN_START y solo con su PID.
    # Asi un SCAN_END de un proceso anterior no puede sostener la conclusion.
    $lastStart = -1
    for ($i = 0; $i -lt $allScanLines.Count; $i++) {
        if ($allScanLines[$i] -match 'stage=SCAN_START') { $lastStart = $i }
    }
    $scanLines = @()
    $newScanSeen = $true
    if ($lastStart -ge 0) {
        $pidMatch = [regex]::Match($allScanLines[$lastStart], '^\S+\s+\S+\s+(\d+)\s+')
        if ($pidMatch.Success) {
            $runPid = $pidMatch.Groups[1].Value
            $scanLines = @($allScanLines[$lastStart..($allScanLines.Count - 1)] |
                Where-Object { $_ -match ("^\S+\s+\S+\s+$runPid\s+") })
        } else {
            $scanLines = @($allScanLines[$lastStart..($allScanLines.Count - 1)])
        }
        if ($LaunchApp) {
            # Si el ultimo SCAN_START es el mismo que ya estaba antes de lanzar
            # la app, el reinicio no provoco un escaneo nuevo.
            $preLaunchStarts = @($preLaunchLog | Where-Object { $_ -match 'stage=SCAN_START' })
            if ($preLaunchStarts.Count -gt 0 -and
                $allScanLines[$lastStart] -eq $preLaunchStarts[-1]) {
                $newScanSeen = $false
            }
        }
    } else {
        # Sin SCAN_START no hay ejecucion completa: se conservan las ultimas
        # lineas (p. ej. SCAN_SKIPPED) solo como contexto, sin conclusiones.
        $scanLines = @($allScanLines | Select-Object -Last $LogLines)
        if ($LaunchApp) {
            # Se pidio un escaneo nuevo y no hay ni un SCAN_START: no hay evidencia.
            $newScanSeen = $false
        }
    }
    $hasCompleteRun = ($lastStart -ge 0) -and $newScanSeen
    if (-not $hasCompleteRun) {
        $report.limitations += 'El registro no contiene una ejecucion de escaneo completa (SCAN_START); no se emiten conclusiones de estado.'
    }
    $scanLines = @($scanLines | Select-Object -Last $LogLines)
    $report.scanLog = $scanLines
    if ($scanLines.Count -eq 0) {
        $report.limitations += "No hay lineas $TAG en el buffer. Abre BYNEX (o usa -LaunchApp) y repite el diagnostico."
    }
}

# ---------------------------------------------------------------- conclusion
$joinedLog = ($report.scanLog -join "`n")
$rootEntries = @($report.storage.rootEntries)
$nesBucket = $report.systemFolders['nes']
$hasScanEnd = $hasCompleteRun -and ($joinedLog -match 'stage=SCAN_END')
$hasReady = $hasCompleteRun -and ($joinedLog -match 'stage=SCAN_END status=READY')
$acceptedSeen = 0
if ($joinedLog -match 'accepted=(\d+)') { $acceptedSeen = [int]$Matches[1] }

if ($devices.Authorized) {
    if ($report.installed -and $report.installed.versionName -notmatch '0\.2\.1') {
        $report.conclusion += "La version instalada no es la correctiva 0.2.1-library-fix: instala el APK antes de validar."
    }
    if (-not $report.storage.rootExists) {
        $report.conclusion += "adb shell no ve la carpeta $RomRoot. Revisa la ruta real o el espacio de almacenamiento."
    }
    if ($report.preferences.readable -and $report.preferences.romRoot -and $report.preferences.romRoot -ne $RomRoot) {
        $report.conclusion += "La raiz guardada en la app ($($report.preferences.romRoot)) no coincide con -RomRoot ($RomRoot)."
    }
    if ($hasCompleteRun -and $joinedLog -match 'status=ROOT_UNREADABLE') {
        $report.conclusion += 'El proceso de BYNEX no puede listar la raiz (ROOT_UNREADABLE): falta acceso efectivo a todos los archivos.'
    }
    if ($hasCompleteRun -and $joinedLog -match 'status=ROOT_MISSING') {
        $report.conclusion += 'El proceso de BYNEX no ve la ruta configurada (ROOT_MISSING): la ruta es distinta a la real.'
    }
    if ($hasCompleteRun -and $joinedLog -match 'status=NO_SYSTEM_FOLDERS') {
        $report.conclusion += 'La raiz es legible pero no contiene carpetas nes/snes/... (NO_SYSTEM_FOLDERS).'
    }
    if ($hasCompleteRun -and $joinedLog -match 'status=EMPTY_LIBRARY') {
        $report.conclusion += 'Hay carpetas de sistema pero ningun archivo admitido (EMPTY_LIBRARY). Revisa reason= en REJECTED.'
    }
    if ($hasCompleteRun -and $joinedLog -match 'reason=extension_no_admitida') {
        $report.conclusion += 'Se rechazaron archivos por extension: comprueba que la ROM tenga una extension admitida y este en la carpeta de su sistema (p. ej. .sfc en snes/).'
    }
    if ($hasReady -and $joinedLog -match 'stage=FILTER before=\d+ after=0') {
        $report.conclusion += 'El escaneo encontro ROMs pero los filtros ocultaron todas: usa Restablecer filtros.'
    }
    if ($hasReady -and $acceptedSeen -gt 0) {
        $report.conclusion += "El proceso de BYNEX ve y acepta las ROMs: status=READY, accepted=$acceptedSeen."
    }
    if ($hasCompleteRun -and $joinedLog -match 'isExternalStorageManager=true' -and $joinedLog -match 'status=ROOT_UNREADABLE') {
        $report.conclusion += 'El permiso figura concedido pero el listado falla: es un bloqueo efectivo (MIUI/politica), no un grant ausente.'
    }
    if ($nesBucket -and $nesBucket.accepted -gt 0 -and $hasScanEnd -and $acceptedSeen -eq 0) {
        $report.conclusion += 'adb shell ve ROMs .nes en nes/ pero el escaneo de la app no las acepta: compara los registros SYSTEM/REJECTED.'
    }
    if ($hasCompleteRun -and $report.storage.romStat -and -not $report.storage.romSizeMatches) {
        $report.conclusion += 'El tamano de la ROM no es 65552 bytes: confirma que es el archivo esperado.'
    }
    if (-not $hasCompleteRun -and $joinedLog -match 'stage=SCAN_SKIPPED') {
        $report.conclusion += 'El registro solo muestra SCAN_SKIPPED (no hubo escaneo nuevo): no se afirma nada sobre la biblioteca. Usa -LaunchApp o "Actualizar biblioteca".'
    }
    if ($report.conclusion.Count -eq 0) {
        $report.conclusion += 'Sin hallazgos automaticos: revisa las secciones de log y de carpetas de sistema.'
    }
}

$report.limitations += 'adb shell se ejecuta como usuario shell: que vea la carpeta NO demuestra que el proceso de BYNEX la vea.'
$report.limitations += 'El script no concede permisos ni modifica nada; si falta acceso, se indica como accion manual.'
$report.limitations += "Un Intent o un escaneo correcto no demuestran que el juego arranque: eso requiere mirar la pantalla del telefono."

# ---------------------------------------------------------------- salida
if (-not (Test-Path -LiteralPath $OutputDir)) {
    New-Item -ItemType Directory -Path $OutputDir | Out-Null
}

$jsonPath = Join-Path $OutputDir 'library-report.json'
$report | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $jsonPath -Encoding UTF8

$md = New-Object System.Text.StringBuilder
function Add-Line { param([string]$Text) [void]$md.AppendLine($Text) }

Add-Line '# Informe de diagnostico de biblioteca - BYNEX Retro'
Add-Line ''
Add-Line "**Generado:** $($started.ToString('yyyy-MM-dd HH:mm:sszzz'))  "
Add-Line "**Script:** diagnose-library.ps1 v$ScriptVersion (solo lectura)  "
Add-Line "**Paquete:** $Package  "
Add-Line "**Raiz configurada:** $RomRoot  "
Add-Line ''
Add-Line '> Informe generado sin modificar el dispositivo: sin root, sin cambios de permisos y sin tocar ROMs ni preferencias.'
Add-Line ''
Add-Line '## 1. Dispositivo y version'
Add-Line ''
Add-Line '| Campo | Valor |'
Add-Line '|---|---|'
Add-Line "| Dispositivo autorizado | $($report.device.authorized) |"
Add-Line "| Version instalada | $($report.installed.versionName) |"
Add-Line "| versionCode | $($report.installed.versionCode) |"
Add-Line ''
Add-Line '## 2. Permiso de almacenamiento'
Add-Line ''
Add-Line '| Comprobacion | Salida |'
Add-Line '|---|---|'
Add-Line "| Declarado en manifest | $($report.permissions.declaredInManifest) |"
Add-Line "| appops get MANAGE_EXTERNAL_STORAGE | $((@($report.permissions.appopsPackage) -join ' ').Trim()) |"
Add-Line ''
Add-Line '## 3. Carpeta de ROMs'
Add-Line ''
Add-Line '| Comprobacion | Salida |'
Add-Line '|---|---|'
Add-Line "| adb shell ve la raiz | $($report.storage.shellCanSeeRoot) |"
Add-Line "| Ruta canonica | $($report.storage.canonical) |"
Add-Line "| Entradas en la raiz | $((@($report.storage.rootEntries) -join ', ')) |"
Add-Line "| stat de la ROM | $($report.storage.romStat) |"
Add-Line ''
Add-Line '## 4. Archivos por carpeta de sistema'
Add-Line ''
Add-Line '| Carpeta | Existe | Entradas | Aceptadas | Rechazadas |'
Add-Line '|---|---|---|---|---|'
foreach ($folder in $SystemFolders) {
    $bucket = $report.systemFolders[$folder]
    Add-Line "| $folder | $($bucket.exists) | $($bucket.entries) | $($bucket.accepted) | $((@($bucket.rejected) -join ', ')) |"
}
Add-Line ''
Add-Line '## 5. Preferencias guardadas'
Add-Line ''
if ($report.preferences.readable) {
    Add-Line '| Clave | Valor |'
    Add-Line '|---|---|'
    Add-Line "| rom_root | $($report.preferences.romRoot) |"
    Add-Line "| scan_depth | $($report.preferences.scanDepth) |"
    Add-Line "| system_filter | $($report.preferences.systemFilter) |"
    Add-Line "| favorites_only | $($report.preferences.favoritesOnly) |"
    Add-Line "| sort_order | $($report.preferences.sortOrder) |"
} else {
    Add-Line "No legibles: $($report.preferences.error)"
}
Add-Line ''
Add-Line '## 6. Registro BYNEX_SCAN (lo que ve el proceso de la app)'
Add-Line ''
Add-Line '```text'
foreach ($line in $report.scanLog) { Add-Line $line }
if ($report.scanLog.Count -eq 0) { Add-Line '(sin lineas)' }
Add-Line '```'
Add-Line ''
Add-Line '## 7. Conclusion automatica'
Add-Line ''
foreach ($item in $report.conclusion) { Add-Line "- $item" }
Add-Line ''
Add-Line '## 8. Limitaciones'
Add-Line ''
foreach ($item in $report.limitations) { Add-Line "- $item" }
Add-Line ''
Add-Line '---'
Add-Line ''
Add-Line 'Siguiente paso manual (si hay permiso insuficiente): Ajustes de Android -> Aplicaciones ->'
Add-Line 'BYNEX Retro -> Permisos -> Acceso a todos los archivos. El script no lo hace por ti.'

$mdPath = Join-Path $OutputDir 'library-report.md'
$md.ToString() | Set-Content -LiteralPath $mdPath -Encoding UTF8

Write-Host "Informe: $mdPath"
Write-Host "Datos:   $jsonPath"
if ($devices.Authorized) {
    Write-Host ('ROMs aceptadas por carpeta: nes={0}' -f $report.systemFolders['nes'].accepted)
} else {
    Write-Host 'Sin dispositivo: el informe indica la limitacion y no inventa resultados.'
    exit 2
}
