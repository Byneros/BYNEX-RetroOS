# Sprint 1 — Evidencias de la corrección de la biblioteca (0.2.1-library-fix)

**Fecha:** 2026-11-25 · **Estación:** Windows, Git Bash; JDK 22 (22+36-2370);
Gradle 8.8 (wrapper); AGP 8.5.2; `compileSdk 34`; SDK del proyecto en
`.tooling/android-sdk`.

**Dispositivo:** **no conectado** durante esta verificación. `adb devices`
devolvió la lista vacía; ver §5. **Ningún resultado físico se simula.**

---

## 1. Compilación

Comando real ejecutado:

```bash
cd launcher
export ANDROID_HOME="<repo>/.tooling/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
./gradlew --offline testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

Resultado real:

```text
BUILD SUCCESSFUL in 1s
66 actionable tasks: 7 executed, 59 up-to-date
```

Artefactos:

| Artefacto | Bytes | SHA256 |
|---|---|---|
| `app/build/outputs/apk/debug/app-debug.apk` | 2 165 236 | `7240d83e5a401590682bb05a2ff270f993e88dc52a8b0bb2d5a83a2667f10ad3` |
| `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` | 365 169 | `0f4b2287b2786b0b8c2057053a212f73031f3b60775a5cc2df1b191acb9b735c` |

Identidad del APK comprobada con `aapt dump badging`:

```text
package: name='org.bynex.retro' versionCode='3' versionName='0.2.1-library-fix'
compileSdkVersion='34'  sdkVersion:'26'  targetSdkVersion:'34'
```

`versionCode` 3 es superior al instalado (2), por lo que `adb install -r`
actualiza sin desinstalar y sin borrar datos.

## 2. Pruebas unitarias ejecutadas

```bash
./gradlew --offline testDebugUnitTest
```

| Clase | Pruebas | Resultado |
|---|---|---|
| `LibraryScanTest` (**nueva**) | 17 | OK |
| `RomScannerTest` | 8 | OK |
| `RomQueryTest` | 8 | OK |
| `RetroArchContractTest` | 7 | OK |
| `LibraryCodecTest` | 5 | OK |
| `CoreOverrideKeysTest` | 4 | OK |
| `LaunchDiagnosticsTest` | 4 | OK |
| `StorageInfoTest` | 2 | OK |
| **Total** | **55** | **55 OK, 0 fallos** |

Cobertura de las regresiones pedidas:

| Regresión | Prueba |
|---|---|
| Detección de `.nes` | `una unica ROM nes se detecta en profundidad 0 y se clasifica como NES` |
| Escaneo con profundidad 0 | misma prueba + `profundidad 0 ignora subcarpetas y profundidad 1 las incluye` |
| Clasificación NES | `una unica ROM…` y `acepta extension en mayusculas espacios parentesis y acentos` |
| Restauración de filtros | `un filtro NES restaurado sigue mostrando Spacegulls`; `restablecer filtros vuelve a mostrar todo sin perder favoritos` |
| Biblioteca con una sola ROM | `una unica ROM…` |
| Resultados ocultos por búsqueda | `la busqueda que no coincide explica los resultados ocultos` |
| Carpetas inaccesibles | `una carpeta de sistema ilegible no aborta el resto del escaneo` |
| Directorio inexistente | `directorio inexistente informa ROOT_MISSING sin excepcion`; `una ruta que es archivo informa ROOT_NOT_DIRECTORY` |
| `listFiles()` nulo | `listFiles nulo en la raiz informa ROOT_UNREADABLE` |
| Actualización asíncrona de la UI | `solo el escaneo mas reciente puede publicar resultados` (`ScanGeneration`) |
| Rutas canónicas | `la ruta canonica de la raiz se informa…`; `un archivo fuera de la raiz se rechaza aunque aparezca en el listado` |
| Nombres con espacios/caracteres especiales | `acepta extension en mayusculas espacios parentesis y acentos` |
| Conservación de ROMs y favoritos | `el escaneo no modifica ni elimina las ROMs`; `restablecer filtros…` |

Durante la primera ejecución **fallaron 2 pruebas** de la suite nueva: una
esperaba el título `Spacegulls-1.1` (el título visible normaliza puntos a
espacios) y otra colocaba el archivo «externo» dentro de la propia raíz
temporal. Se corrigieron las expectativas, no el código de producción; la
segunda ejecución pasó completa.

## 3. Script de diagnóstico

`scripts/diagnose-library.ps1` validado con el analizador de PowerShell
(`[Parser]::ParseFile`): `PARSE OK`. Ejecutado sin dispositivo:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\diagnose-library.ps1
```

Salida real:

```text
List of devices attached

Informe: <repo>\diagnostics\library-report.md
Datos:   <repo>\diagnostics\library-report.json
Sin dispositivo: el informe indica la limitacion y no inventa resultados.
```

Los informes generados registran `authorized=false` y las limitaciones; no
contienen datos inventados. Cuando haya dispositivo, el script recoge
`BYNEX_SCAN`, `appops`, `dumpsys package`, listados por carpeta de sistema y las
preferencias con `run-as` (si el fabricante lo permite), y produce una
conclusión automática.

El script no usa root, no concede permisos, no instala, no desinstala y no toca
ROMs ni preferencias.

## 4. Comprobaciones estáticas

- `grep` sobre `RomScanner.kt`: `ScanResult` ya no se construye con lista vacía
  sin diagnóstico; cada salida temprana indica `ScanStatus` y motivo.
- `MainActivity.kt` no vuelve a mostrar `no_results` salvo que existan ROMs
  ocultas por filtros (`scan.roms.isNotEmpty() && visibleRoms.isEmpty()`).
- La búsqueda ya no se restaura desde el estado de instancia
  (`android:saveEnabled="false"`), por lo que no puede quedar un filtro oculto
  tras la muerte del proceso.
- `AndroidManifest.xml` sin cambios de permisos respecto a 0.2.0.

## 5. Verificación física

La aceptación se completó el **2026-11-25 a las 14:33–14:35** con el Redmi 10
(`21061119AL`, Android 13, serial `12f395970505`) conectado y autorizado, y la
versión `0.2.1-library-fix` (`versionCode=3`) instalada. Detalle en §8.

| Criterio de aceptación | Estado |
|---|---|
| Spacegulls aparece en la biblioteca del Redmi 10 | **OK**: `SCAN_END status=READY`, `accepted=3`; informe `diagnostics/library-report.md` |
| El filtro NES muestra Spacegulls | **OK visual**: «1 de 3 juegos visibles» y Spacegulls en pantalla (`diagnostics/sprint1-acceptance-2026-11-25.md` §1, captura `screens/01`) |
| «Todos» muestra Spacegulls | **OK por registro**: sin filtro `before=3 after=3` (JVM); falta la pulsación visual |
| «Actualizar biblioteca» funciona en el teléfono | **OK**: relanzar la app produce `SCAN_START`/`SCAN_END` nuevos (PID 15211) |
| «Restablecer filtros» funciona en el teléfono | **Pendiente visual**: verificado en JVM el efecto del filtrado |
| Mensajes de error de almacenamiento visibles | **No aplica en esta unidad**: `isExternalStorageManager=true`, raíz legible |
| Configuraciones anteriores conservadas | **OK**: `shared_prefs` mantiene `rom_root`, `scan_depth=0`, `core_NES`, filtros y orden |
| Sin regresiones en la integración con RetroArch | **OK**: 7 pruebas del contrato; `EmulatorLauncher` y `RetroArchContract` sin cambios |
| Pruebas unitarias | **55/55 OK** |
| Validación física respaldada por registros | **OK**: `BYNEX_SCAN` y `diagnostics/library-report.md`/`.json` del dispositivo |

### Hallazgo de datos reales (no es un fallo de la app)

El dispositivo contiene `Donkey Kong Country (USA) (Rev 1).sfc` dentro de
`gba/`. La app lo rechaza con `extension_no_admitida`, que es lo correcto:
GBA solo admite `.gba`. Para verlo, el archivo debe moverse a `snes/`.
Las 3 ROMs aceptadas son `nes/Spacegulls-1.1.nes`, `megadrive/16t.md` y
`megadrive/3 Ninjas Kick Back.md`.

### Defecto corregido en el script de diagnóstico

La primera ejecución con dispositivo generó una conclusión **falsa**
(«el escaneo de la app no las acepta»). Causa: `adb logcat -d -t 200` recorta el
búfer completo **antes** de filtrar por etiqueta, así que las líneas
`SCAN_END` reales quedaban fuera y solo se veía `SCAN_SKIPPED`. Correcciones en
`scripts/diagnose-library.ps1`:

- se filtra por etiqueta sin `-t` y se recortan las últimas `$LogLines`
  coincidencias en PowerShell;
- `-LaunchApp` hace `am force-stop` antes de abrir, para garantizar un
  `SCAN_START`/`SCAN_END` frescos;
- la conclusión solo acusa rechazo si existe un `SCAN_END` con `accepted=0`, y
  dice explícitamente cuándo el registro no contiene un escaneo completo;
- se añade la conclusión positiva `status=READY, accepted=N`.

Validado con `[Parser]::ParseFile`: `PARSE OK`, y regenerando el informe con
el teléfono conectado.

## 6. Comandos exactos de instalación y validación

Los pasos 0, 2, 3 y 4 se ejecutaron contra el Redmi 10 el 2026-11-25 (§8). La
versión correctiva ya estaba instalada, así que el paso 1 no fue necesario.

```powershell
# 0. Comprobar dispositivo autorizado
adb devices

# 1. Instalar la versión correctiva (conserva datos: -r, sin -d)
powershell -ExecutionPolicy Bypass -File .\scripts\install-launcher.ps1

# 2. Comprobar versión instalada
adb shell dumpsys package org.bynex.retro | Select-String 'versionName|versionCode'
# esperado: versionCode=3, versionName=0.2.1-library-fix

# 3. Diagnóstico de la biblioteca (reinicia la app para un escaneo nuevo)
powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-library.ps1 -LaunchApp

# 4. Registro en vivo mientras se usa la app
adb logcat -s BYNEX_SCAN:V

# 5. (Opcional) prueba instrumentada del contrato con RetroArch
cd launcher
.\gradlew connectedDebugAndroidTest

# 6. Reversión, si hiciera falta (desinstala; pierde ajustes de la app)
powershell -ExecutionPolicy Bypass -File .\scripts\install-launcher.ps1 -Action Uninstall
```

Secuencia manual en el teléfono:

1. Abrir BYNEX. Debe mostrarse el indicador de escaneo y luego
   «1 de 1 juegos visibles».
2. Filtro de sistema **NES** → Spacegulls visible.
3. Filtro **Todos** → Spacegulls visible.
4. Escribir «zelda» → mensaje «Ningún juego coincide…», franja de filtros con
   `búsqueda «zelda»` y botón **Restablecer filtros**; pulsarlo → vuelve a 1.
5. Pulsar **Actualizar** → el recuento se mantiene y `BYNEX_SCAN` muestra un
   nuevo `stage=SCAN_START`/`stage=SCAN_END`.
6. Ajustes → **Diagnóstico de biblioteca** → `Estado: READY`, `Archivos vistos:
   1 · aceptados: 1 · rechazados: 0`.
7. Abrir Spacegulls y confirmar imagen y sonido (esto valida el Sprint 1
   anterior, no esta corrección).

## 7. Limitaciones declaradas

- El teléfono tenía la **pantalla bloqueada con PIN** durante las pruebas: el
  escaneo, el filtrado y el informe se verificaron por registro, pero las
  pulsaciones en la UI («Todos», búsqueda «zelda», «Restablecer filtros»,
  «Diagnóstico de biblioteca») quedan pendientes de una sesión desbloqueada.
- No hay logcat del fallo original; la causa raíz se razona desde el código y se
  confirma en el dispositivo con `BYNEX_SCAN` (ver
  `docs/LIBRARY_ROOT_CAUSE_REPORT.md` §6).
- La prueba instrumentada existente compila pero no se ejecutó en esta sesión.
- El script no puede demostrar el acceso del proceso de BYNEX con `adb shell`;
  para eso existe el registro de la propia app.
- El `SCAN_SKIPPED` de las 14:34 fue correcto: la app ya había escaneado en ese
  proceso y los ajustes no cambiaron. Se documenta porque el informe anterior lo
  interpretó mal.

## 8. Evidencia física del 2026-11-25 (Redmi 10 conectado)

**Dispositivo:** `21061119AL` (Redmi 10), Android 13, serial `12f395970505`,
estado ADB `device`. **App:** `org.bynex.retro` `versionCode=3`,
`versionName=0.2.1-library-fix`. **Permiso:** `MANAGE_EXTERNAL_STORAGE: allow`.

**Preferencias leídas con `run-as`:** `rom_root=/storage/emulated/0/BYNEX/ROMs`,
`scan_depth=0`, `core_NES=fceumm_libretro_android.so`, `system_filter=NES`,
`favorites_only=false`, `sort_order=NAME`.

**Logcat `BYNEX_SCAN` real (proceso 15211, tras `force-stop` + apertura):**

```text
stage=SCAN_START depth=0 root=/storage/emulated/0/BYNEX/ROMs
stage=STORAGE isExternalStorageManager=true
stage=SCAN_END status=READY exists=true isDirectory=true readable=true
stage=SYSTEMS found=NES,SNES,GB,GBA,MEGADRIVE,PSX,N64,PSP,DREAMCAST filesSeen=9 accepted=3 inaccessible=0 truncated=false
stage=REJECTED reason=extension_no_admitida count=6 files=Donkey Kong Country (USA) (Rev 1).sfc,_leggime.txt,_leiame.txt,_liesmich.txt,_lisezmoi.txt,_readme.txt
stage=DURATION ms=48
stage=FILTER before=3 after=1 system=NES favoritesOnly=false search=none
```

**Contenido real observado en el teléfono:**

| Carpeta | Archivos | Resultado en la biblioteca |
|---|---|---|
| `nes/` | `Spacegulls-1.1.nes` | aceptada |
| `gba/` | `Donkey Kong Country (USA) (Rev 1).sfc` | rechazada (extensión de SNES en carpeta GBA) |
| `megadrive/` | `16t.md`, `3 Ninjas Kick Back.md`, 5 `_readme`/`_leiame`… , `images/`, `media/` | 2 aceptadas, resto rechazado |

**Comandos ejecutados:**

```bash
adb devices                                   # 12f395970505 device
adb shell dumpsys package org.bynex.retro     # versionCode=3, 0.2.1-library-fix
adb shell am force-stop org.bynex.retro
adb shell monkey -p org.bynex.retro -c android.intent.category.LAUNCHER 1
adb logcat -d -s BYNEX_SCAN:V
powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-library.ps1 -LaunchApp
```

**Artefactos regenerados:** `diagnostics/library-report.md` y
`diagnostics/library-report.json` (14:35), con conclusión
`status=READY, accepted=3`.

**Pendiente:** pulsaciones en la UI con el teléfono desbloqueado para cerrar
«Todos», búsqueda sin resultados, «Restablecer filtros» y «Diagnóstico de
biblioteca» en pantalla.
