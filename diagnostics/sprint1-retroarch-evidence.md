# Sprint 1 — Evidencias de la corrección de integración con RetroArch

**Fecha:** 2026-11-24 · **Equipo de pruebas:** estación de desarrollo Windows
(JDK 22, Gradle 8.8, AGP 8.5.2, compileSdk 34) · **Dispositivo:** no conectado
durante esta verificación.

Este documento registra **solo** lo que se ejecutó. La aceptación en el Xiaomi
Redmi 10 `selene` queda pendiente y debe confirmarla el usuario.

**Estado de la ejecución en dispositivo (2026-11-24):** `adb devices` no listó
ningún dispositivo conectado. Tanto `scripts/diagnose-retroarch.ps1` como
`scripts/test-matrix.ps1` abortan con «No hay dispositivo ADB autorizado»; no hay
logcat ni resultados de matriz que registrar y no se simulan.

---

## 1. Compilación

```bash
cd launcher
ANDROID_HOME=<sdk> ./gradlew --offline testDebugUnitTest assembleDebug
```

Resultado real:

```
BUILD SUCCESSFUL in 8s
```

APK generado: `launcher/app/build/outputs/apk/debug/app-debug.apk`
(2.198.876 bytes; `versionCode=2`, `versionName=0.2.0-retroarch-contract`;
`minSdk=26`, `compileSdk=34`), verificado con `aapt dump badging`.

Compilación de la prueba instrumentada:

```bash
./gradlew --offline assembleDebugAndroidTest   # BUILD SUCCESSFUL
```

## 2. Pruebas automatizadas ejecutadas

```bash
./gradlew --offline testDebugUnitTest
```

| Clase | Pruebas | Resultado |
|---|---|---|
| `RetroArchContractTest` (nueva) | 7 | OK |
| `LaunchDiagnosticsTest` (nueva) | 4 | OK |
| `CoreOverrideKeysTest` (nueva) | 4 | OK |
| `LibraryCodecTest` | 5 | OK |
| `RomQueryTest` | 8 | OK |
| `RomScannerTest` | 8 | OK |
| `StorageInfoTest` | 2 | OK |
| **Total** | **38** | **38 OK, 0 fallos** |

Cobertura de las regresiones clave:

- `LIBRETRO` se normaliza a `*_libretro_android.so` y la ruta final es absoluta.
- La carpeta por defecto es `/data/user/0/<pkg>/cores` y **no** `/data/data/...`.
- `libretro_directory` solo se acepta si es ruta absoluta.
- `PRESENT` / `MISSING` / `UNVERIFIED` se distinguen según legibilidad.
- NES usa FCEUmm; cada sistema conserva su núcleo recomendado.
- El registro de diagnóstico no incluye rutas completas ni saltos de línea.
- La clave de un override por juego recupera la ruta exacta (espacios, acentos,
  paréntesis) y no se confunde con `core_nes`; el valor exportado no contiene
  `/`, `=` ni saltos de línea.

Prueba instrumentada `RetroArchLaunchIntegrationTest`
(`app/src/androidTest/...`): **compila pero no se ha ejecutado** aquí porque no
hay dispositivo conectado. Comprueba en el dispositivo que el Intent resuelve a
`com.retroarch.browser.retroactivity.RetroActivityFuture`, que `ROM`/`LIBRETRO`
son rutas absolutas y que el `.so` termina en `_libretro_android.so`.

```bash
cd launcher
./gradlew connectedDebugAndroidTest
```

## 3. Comprobaciones estáticas

- `grep` sobre el APK/código: no se envía `LIBRETRO` sin unir nombre y carpeta
  (`EmulatorLauncher` usa `core.path`).
- El script `scripts/diagnose-retroarch.ps1` se validó con el parser de
  PowerShell (`PARSE OK`).
- `scripts/diagnose-retroarch.ps1` es de solo lectura salvo `-LaunchTest`; no usa
  root, `su`, `pm uninstall`, `settings put` ni `fastboot`.

## 4. Pendiente de verificación física (no ejecutado)

| Criterio de aceptación | Estado |
|---|---|
| Selección del núcleo NES (FCEUmm) | Verificado en tests; en el dispositivo el núcleo figura `UNVERIFIED` y no se puede leer la carpeta privada |
| Spacegulls sin pantalla negra | **FALLA (2026-11-25)**: pantalla negra ≥25 s con el Intent entregado y RetroArch en primer plano; detalle y capturas en `diagnostics/sprint1-acceptance-2026-11-25.md` §3 |
| Imagen y sonido | **FALLA**: no hay imagen; RetroArch abierto sin ROM sí muestra su menú («Sin núcleo») |
| Controles | **No evaluable** sin imagen |
| Regreso a BYNEX | **OK**: al morir RetroArch, BYNEX vuelve a primer plano (observado) |
| Manejo de núcleo no disponible | Verificado en tests del contrato; falta diálogo real |
| Sin regresiones en la biblioteca | Verificado en tests JVM |
| Matriz NES/SNES/GB/GBA/MD/PS1 | **Pendiente**: ver `docs/SYSTEM_TEST_MATRIX.md` |
| Núcleo alternativo por juego | Verificado en tests; falta la comprobación visual |

Secuencia de validación propuesta:

```powershell
# 1. Instalar la nueva versión
powershell -ExecutionPolicy Bypass -File .\scripts\install-launcher.ps1

# 2. Diagnóstico (no lanza nada)
powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-retroarch.ps1 `
  -RomPath /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes

# 3. Prueba de lanzamiento con logcat
powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-retroarch.ps1 `
  -RomPath /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes -LaunchTest

# 4. Prueba instrumentada del contrato
cd launcher; .\gradlew connectedDebugAndroidTest
```

En la app: **Ajustes → Diagnóstico de RetroArch** debe mostrar
`NES: fceumm_libretro_android.so — no verificable (carpeta
/data/user/0/com.retroarch/cores, predeterminada de RetroArch)` antes de la
primera ejecución, y las líneas `stage=INTENT_SENT` / `stage=EMULATOR_OPENED` /
`stage=RUN_UNCONFIRMED` después.

## 5. Limitaciones declaradas

- La aceptación física del 2026-11-25 reprodujo la pantalla negra: ver
  `diagnostics/sprint1-acceptance-2026-11-25.md`. La hipótesis principal es que
  el núcleo FCEUmm no está instalado en RetroArch; falta confirmarlo tras
  descargarlo con el Actualizador en línea.

- No se registró el logcat del fallo original; la causa raíz se deduce del código
  y del comportamiento documentado de RetroArch (ver `docs/ROOT_CAUSE_REPORT.md`).
- No se instaló nada en el dispositivo ni se cambió la configuración de RetroArch.
- La confirmación de "juego ejecutado" es humana por diseño: no existe API
  pública que la demuestre desde otro proceso.
