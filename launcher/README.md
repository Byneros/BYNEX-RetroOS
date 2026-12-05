# BYNEX Retro Launcher — esqueleto

Aplicación Android mínima que actúa como **HOME** del teléfono y lanza ROMs en RetroArch. Es la materialización de `research/AOSP.md` §4.3 y de la arquitectura de `reports/FEASIBILITY_REPORT.md` §5.

**Estado:** compila correctamente (`app-debug.apk`, 2 172 384 bytes, versión **0.2.3-core-check**, `versionCode` 5) con Gradle 8.8, AGP 8.5.2, JDK 22 y SDK 34, con 55 pruebas unitarias en verde. **Biblioteca verificada en el Redmi 10** (`21061119AL`, Android 13): `SCAN_END status=READY accepted=3` y filtro NES → 1 juego visible (capturas en `diagnostics/screens/`). **El lanzamiento de Spacegulls sigue en pantalla negra** incluso después de instalar FCEUmm desde el Actualizador (probadas las variantes de `LIBRETRO`: ruta, nombre y sin extra); el menú de RetroArch sí funciona. La investigación quedó interrumpida porque el teléfono se desconectó de ADB; ver `diagnostics/sprint1-acceptance-2026-11-25.md`. 0.2.2 pide confirmación antes de lanzar un núcleo no verificable y 0.2.3 añade la comprobación de núcleo en Ajustes. El contrato está en `docs/RETROARCH_INTEGRATION.md`, la corrección de la biblioteca en `docs/LIBRARY_ROOT_CAUSE_REPORT.md` y la aceptación pendiente en `docs/MIUI_ACCEPTANCE_GUIDE.md`.

---

## 1. Qué incluye

| Pieza | Archivo | Comportamiento |
|---|---|---|
| Pantalla de inicio | `app/src/main/AndroidManifest.xml` | Activity con `CATEGORY_HOME` + `DEFAULT` |
| Lista de ROMs | `MainActivity.kt` + `activity_main.xml` | Escaneo de `raíz/<sistema>/*.ext` y lista táctil |
| Escaneo | `RomScanner.kt` | Sistemas, carpetas, extensiones y core por sistema, con diagnóstico tipado (`ScanStatus`, `RejectReason`) |
| Estado de la biblioteca | `MainActivity.kt` | «Actualizar», «Restablecer filtros», indicador de escaneo, «N de M juegos visibles», franja de filtros activos y mensajes distintos para carpeta inexistente, sin permiso, sin carpetas de sistema, biblioteca vacía y resultados ocultos |
| Diagnóstico | `ScanLog.kt` + Ajustes | Logcat `BYNEX_SCAN` y «Diagnóstico de biblioteca» desde Ajustes |
| Lanzamiento | `EmulatorLauncher.kt` | Intent explícito a RetroArch con `ROM` y `LIBRETRO` como rutas absolutas; si no está, abre Lemuroid |
| Aviso de núcleo | `MainActivity.kt` + `Settings.kt` | Si el núcleo no se puede verificar, pregunta antes de lanzar («Abrir igualmente» / «Abrir RetroArch» / «Cancelar») y recuerda la decisión por núcleo; confirmar una ejecución en Diagnóstico también la desactiva |
| Comprobación de núcleo | `SettingsActivity.kt` + `activity_settings.xml` | Botón «Comprobar núcleo NES (FCEUmm)»: estado (presente, ausente o no verificable), ruta y pasos para descargarlo, con acceso directo a RetroArch |
| Contrato RetroArch | `RetroArchContract.kt` | Componente, extras y resolución de la carpeta de núcleos (config → `retroarch.cfg` → `/data/user/0/<pkg>/cores`) |
| Diagnóstico | `LaunchLog.kt` + Ajustes | Estados `INTENT_SENT`/`EMULATOR_OPENED`/`RUN_UNCONFIRMED`/`RUN_CONFIRMED`, sin datos personales |
| Núcleo por juego | Menú de la ROM (pulsación larga) | Override por archivo; precedencia juego > sistema > recomendado |
| Abrir con | `EmulatorLauncher.openWith` + `res/xml/file_paths.xml` | Botón «Abrir con» en cada fila o pulsación larga: selector del sistema con la ROM como `content://` (FileProvider) |
| Ajustes | `Settings.kt` + diálogo | Ruta raíz de ROMs persistida en `SharedPreferences` |

Única dependencia del APK: `androidx.core` (FileProvider). Sin red, sin cuentas, sin telemetría. JUnit y AndroidX Test se usan solo en los tests.

La lista muestra la pista «Toca «Abrir con» o mantén pulsada una ROM para abrirla con otra aplicación» cuando hay ROMs. El botón de cada fila es enfocable con D-pad, así que el selector no depende de una pulsación larga.

---

## 2. Estructura de carpetas esperada

```
<raíz de ROMs>/
  nes/
  snes/
  gb/
  gba/
  megadrive/
  psx/
  n64/
  psp/
  dreamcast/
```

El escaneo es de **un nivel**: no entra en subcarpetas. Las extensiones aceptadas y el core asociado están en `RomScanner.kt`:

| Sistema | Carpeta | Core (`LIBRETRO`) |
|---|---|---|
| NES | `nes` | `fceumm_libretro_android.so` |
| SNES | `snes` | `snes9x_libretro_android.so` |
| GB/GBC | `gb` | `gambatte_libretro_android.so` |
| GBA | `gba` | `mgba_libretro_android.so` |
| Mega Drive | `megadrive` | `genesis_plus_gx_libretro_android.so` |
| PS1 | `psx` | `pcsx_rearmed_libretro_android.so` |
| N64 | `n64` | `mupen64plus_next_libretro_android.so` |
| PSP | `psp` | `ppsspp_libretro_android.so` |
| Dreamcast | `dreamcast` | `flycast_libretro_android.so` |

Los núcleos se pueden reasignar por sistema en **Ajustes → Núcleos de RetroArch por sistema**; el nombre se normaliza a `*_libretro_android.so`. La ruta que recibe RetroArch se compone con la carpeta de núcleos configurada, la que declare su `retroarch.cfg` legible o `/data/user/0/<paquete>/cores`.

---

## 3. Compilación

Requisitos: JDK 17+, Android SDK (platform 34, build-tools 34.0.0) y Gradle 8.7+ o Android Studio. Build verificado con JDK 22 y Gradle 8.8.

```bash
cd launcher
gradle wrapper --gradle-version 8.7   # solo la primera vez
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

El wrapper está incluido en el repositorio; no hace falta regenerarlo.

Instalación y rollback por ADB con un dispositivo conectado y autorizado:

```bash
powershell -ExecutionPolicy Bypass -File scripts/install-launcher.ps1                 # instala el APK
powershell -ExecutionPolicy Bypass -File scripts/install-launcher.ps1 -SetHome       # además lo fija como HOME
powershell -ExecutionPolicy Bypass -File scripts/install-launcher.ps1 -Action Status
powershell -ExecutionPolicy Bypass -File scripts/install-launcher.ps1 -Action Uninstall  # rollback
```

`Uninstall` elimina la app y Android vuelve al launcher anterior; no se toca ningún otro dato. El script no hace root ni desbloquea el bootloader.

Diagnóstico de la biblioteca en el dispositivo (solo lectura; genera `diagnostics/library-report.md` y `.json`):

```bash
powershell -ExecutionPolicy Bypass -File scripts/diagnose-library.ps1 -LaunchApp
adb logcat -s BYNEX_SCAN:V
```

Tests unitarios del escaneo y del mapeo de sistemas (JVM, sin emulador ni dispositivo; 55 pruebas):

```bash
cd launcher
./gradlew testDebugUnitTest
```

Tests instrumentados: contrato de RetroArch (`RetroArchLaunchIntegrationTest`) y FileProvider. Requieren dispositivo o emulador conectado:

```bash
./gradlew connectedDebugAndroidTest
```

Al abrir la app por primera vez, Android pedirá el permiso de **acceso a todos los archivos** (necesario para que RetroArch reciba rutas de archivo). Después, en **Ajustes**, indicar la raíz de ROMs (por ejemplo `/storage/emulated/0/roms` o una ruta de microSD).

Para usarla como HOME: Ajustes de Android → Aplicaciones → Aplicación de inicio → BYNEX Retro.

---

## 4. Decisiones de diseño

- **AndroidX mínimo:** solo `androidx.core` por `FileProvider`; el resto es framework. Evita reimplementar un content provider propio.
- **Sin SAF:** RetroArch recibe rutas absolutas, no `content://`; por eso se usa acceso directo al almacenamiento. El `content://` del FileProvider es solo para el selector "Abrir con".
- **Un solo punto de acoplamiento:** RetroArch es la vía principal y Lemuroid el fallback; añadir otro frontend solo toca `EmulatorLauncher.kt`.
- **Visibilidad de paquetes:** el manifest declara `<queries>` para `com.retroarch` y `com.swordfish.lemuroid` (requisito de Android 11+).
- **Escaneo predecible:** un nivel de profundidad y carpetas fijas; evita sorpresas y listas enormes.
- **Kiosco fuera de alcance:** `LOCK_TASK`/device owner queda para una fase posterior (requiere aprovisionamiento por ADB).

---

## 5. Limitaciones conocidas / pendientes

- El escaneo y el filtro NES están verificados en `selene` (por registro y visualmente); «Todos», búsqueda y «Restablecer filtros» siguen sin confirmación visual porque MIUI bloquea `adb shell input` sin la opción de depuración de seguridad.
- El lanzamiento real de Spacegulls no funciona hoy: pantalla negra en RetroArch (probable núcleo FCEUmm ausente). Ver `diagnostics/sprint1-acceptance-2026-11-25.md`.
- El permiso `MANAGE_EXTERNAL_STORAGE` es aceptable para una app instalada manualmente, pero no para Play Store.
- Hay favoritos, historial, carátulas locales y orden, pero no scraping ni perfiles por mando.
- Lemuroid **no acepta archivos por intent**: su manifest solo expone `ACTION_VIEW` para `lemuroid://<paquete>/play-game/id/<id>`, donde `id` es la clave de su base de datos interna. Por eso el fallback abre su pantalla principal para elegir la ROM allí. Para otros emuladores sí existe la pulsación larga → "Abrir con" (`content://`).
- Si no hay ninguno de los dos emuladores, se muestra un aviso.
- El selector muestra las apps que declaren `ACTION_VIEW` para el MIME del sistema; si ninguna, reintenta con `*/*`. Algunos emuladores solo aceptan rutas, no `content://`.
- El `root-path` del FileProvider expone cualquier ruta legible por la app (necesario para microSD); el provider no está exportado y solo concede lectura por intent.
- Tests unitarios JVM para `RomScanner` y el mapeo de sistemas; test instrumentado del FileProvider que **compila pero no se ha ejecutado** (sin dispositivo). Sin CI.
- Aceptación física parcial de 0.2.1-library-fix en el Redmi 10 (escaneo y filtro NES por registro); faltan las pulsaciones de UI y el lanzamiento real de Spacegulls: `diagnostics/sprint1-library-fix-evidence.md`.
- **Licencia pendiente de decisión** (GPLv3 o Apache-2.0, según `research/AOSP.md` §4.3). Hasta fijarla, el código no debe distribuirse como producto.

---

## 6. Relación con el resto del proyecto

| Documento | Relación |
|---|---|
| `research/AOSP.md` §4.3 | Diseño mínimo del launcher |
| `reports/FEASIBILITY_REPORT.md` §5 | Arquitectura de Fase 1 |
| `docs/BENCHMARK_PROTOCOL.md` | Protocolo para medir lo que este launcher lanza |
| `docs/RECOVERY_PLAN.md` | Recuperación si una fase posterior falla |
