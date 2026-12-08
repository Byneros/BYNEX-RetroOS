# BYNEX Retro Launcher — esqueleto

Aplicación Android mínima que actúa como **HOME** del teléfono y lanza ROMs en RetroArch. Es la materialización de `research/AOSP.md` §4.3 y de la arquitectura de `reports/FEASIBILITY_REPORT.md` §5.

**Estado:** compila correctamente (`app-debug.apk`, versión **0.4.0-github-provider**, `versionCode` 11) con Gradle 8.8, AGP 8.5.2, JDK 22 y SDK 34, con **197 pruebas unitarias en verde** (21 clases). Nueve clases instrumentadas (25 métodos) compilan pero aún no se han ejecutado en el teléfono. **Biblioteca verificada en el Redmi 10** (`21061119AL`, Android 13): `SCAN_END status=READY accepted=4` y filtro NES + búsqueda comprobados en pantalla (`diagnostics/screens/16-bynex-busqueda-catalogo.png`). **El lanzamiento de Spacegulls ya se ejecuta**: la pantalla negra era RetroArch 1.22.2 sin permisos de almacenamiento; con la ROM por SAF arranca con imagen y audio (`diagnostics/saf-launch-evidence-2026-12-07.md`), pendiente la confirmación táctil de controles. **GC-2 (gestor de descargas)** implementado y probado en el dispositivo: pausa, reanudación por `Range` y SHA-256 verificado en `Download/BYNEX/Downloads/…`. **GC-3 (instalación en biblioteca)** conecta esa descarga con `MediaValidator`, copia la ROM a `<raíz>/<sistema>/`, la carátula local a `covers/` y guarda los metadatos del juego; queda cubierto por pruebas JVM y por `LibraryInstallInstrumentedTest` sobre el almacenamiento del dispositivo, pero no por un flujo verificado en pantalla. **GC-4 (base de datos local)** sustituye los cuatro `SharedPreferences` por `bynex.db` (SQLite del framework, sin dependencias nuevas) e importa una sola vez ajustes, favoritos, historial, cola y metadatos de 0.2.x; el recorrido real de la migración tampoco se ha probado en el teléfono. **GC-6 (Game Center)** añade la pantalla «Catálogo»: búsqueda, filtro por sistema, orden, paginación y ficha con la acción disponible (jugar, descargar o abrir tienda) sobre los proveedores locales (`LocalRomProvider` y, si existe, `assets/catalog.json`); está cubierta por pruebas JVM, sin recorrido en pantalla. **GC-5 (proveedores en línea)** añade el proveedor de GitHub Releases: solo consulta los repositorios que el operador declare en `assets/providers.json`, exige licencia SPDX que autorice distribuir, publica únicamente assets con extensión de ROM por HTTPS y solo permite descargar los que traen digest SHA-256, con presupuesto de 60 peticiones por hora; probado en JVM con transporte simulado y con una consulta real a `api.github.com` sobre tres repositorios MIT/GPL (`diagnostics/github-live-evidence-2026-12-08.md`). `assets/providers.example.json` trae la plantilla comentada y Ajustes → «Proveedores del catálogo» valida la configuración incluida en el APK. El contrato de RetroArch está en `docs/RETROARCH_INTEGRATION.md`, la corrección de la biblioteca en `docs/LIBRARY_ROOT_CAUSE_REPORT.md`, la aceptación pendiente de UI en `docs/MIUI_ACCEPTANCE_GUIDE.md` y la sesión de verificación en `docs/DEVICE_SESSION_RUNBOOK.md`.

### Versiones

Una sola tabla para todo el proyecto; el detalle por sprint sigue en `docs/SPRINT_STATUS_REPORT.md`.

| Versión | `versionCode` | Hito | Verificación |
|---|---|---|---|
| 0.2.1-library-fix | 3 | Escaneo con diagnóstico, estados de fallo, «Actualizar» y filtros | Dispositivo (parcial: falta la aceptación táctil) |
| 0.2.2-core-warning | 4 | Aviso de núcleo no verificado antes de lanzar | Compila; diálogo sin ver en pantalla |
| 0.2.3-core-check | 5 | Botón «Comprobar núcleo NES» en Ajustes | Compila; botón sin ver en pantalla |
| 0.2.4-saf | 6 | Lanzamiento por SAF: resuelve la pantalla negra | Dispositivo: imagen y audio (`diagnostics/saf-launch-evidence-2026-12-07.md`) |
| 0.2.5-downloads | 7 | Cola de descargas GC-2 con pausa, `Range` y SHA-256 | Dispositivo: 2/2 instrumentadas |
| 0.2.6-gc3-install | 8 | Instalación GC-3 en la biblioteca con carátula y metadatos | JVM 11 pruebas; pantalla sin ver |
| 0.2.7-gc4-database | 9 | SQLite `bynex.db` con migración única desde 0.2.x | JVM 6 pruebas; migración sin recorrer en el teléfono |
| 0.3.0-game-center | 10 | Game Center GC-6 sobre proveedores locales | JVM 16 pruebas; pantalla sin ver |
| 0.4.0-github-provider | 11 | Proveedor GC-5 de GitHub Releases declarado en `assets/providers.json` | JVM 20 pruebas + 1 en vivo contra `api.github.com`; pantalla sin recorrer |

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
| Cola de descargas (GC-2) | `Downloads.kt` + `DownloadEngine.kt` + `AndroidDownloads.kt` | Solo autoriza licencia libre + HTTPS + SHA-256; pausa y reanudación por `Range` sobre un `.part`, hash verificado antes de instalar en `Download/BYNEX/Downloads/<proveedor>/<sistema>/` |
| Game Center (GC-6) | `GameCenter.kt` + `GameCenterActivity.kt` + `activity_game_center.xml` | Catálogo unificado de los proveedores locales: búsqueda, filtro por sistema, orden, paginación y ficha con la acción disponible (jugar, descargar con formulario prellenado o abrir tienda) y el motivo cuando no hay ninguna |
| Proveedor GitHub (GC-5) | `GitHubProvider.kt` + Ajustes | Lee la ficha y las versiones de los repositorios declarados en `assets/providers.json`; solo publica assets de ROM con licencia SPDX que autorice distribuir, URL HTTPS y, para descarga, digest SHA-256; informa el fallo de cada repositorio sin ocultar los demás y respeta un presupuesto de 60 peticiones por hora. La plantilla `assets/providers.example.json` está comentada y el botón «Proveedores del catálogo» de Ajustes valida el archivo incluido en el APK |
| Pantalla de descargas | `DownloadsActivity.kt` + `activity_downloads.xml` | Cola visible con progreso, pausar/reanudar/cancelar/quitar, alta manual de un enlace autorizado (URL HTTPS + SHA-256 + licencia confirmada) e instalación en la biblioteca al completarse |
| Instalación en biblioteca (GC-3) | `LibraryInstall.kt` + `InstalledGames.kt` | Valida el archivo con `MediaValidator`, exige el SHA-256 declarado, copia a `<raíz>/<sistema>/` con pistas de CUE/BIN, copia la carátula local a `covers/` y registra título, licencia, proveedor, hash y fecha |
| Núcleo por juego | Menú de la ROM (pulsación larga) | Override por archivo; precedencia juego > sistema > recomendado |
| Abrir con | `EmulatorLauncher.openWith` + `res/xml/file_paths.xml` | Botón «Abrir con» en cada fila o pulsación larga: selector del sistema con la ROM como `content://` (FileProvider) |
| Ajustes | `Settings.kt` + diálogo | Ruta raíz de ROMs, profundidad, filtros y núcleos persistidos en la base local |
| Datos locales (GC-4) | `BynexDatabase.kt` | SQLite `bynex.db`: ajustes con tipo, juegos instalados, cola de descargas, favoritos e historial, con migración única desde las preferencias de 0.2.x |

Única dependencia del APK: `androidx.core` (FileProvider). Sin cuentas, sin telemetría y sin servicios de terceros: la red solo se usa para descargar contenido libre y autorizado por HTTPS (GC-2). JUnit y AndroidX Test se usan solo en los tests.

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

Tests unitarios del escaneo, del catálogo, de las descargas, de la instalación, de la migración de preferencias y del Game Center (JVM, sin emulador ni dispositivo; 197 pruebas, incluidas las del transporte HTTP con un servidor local y el proveedor de GitHub con transporte simulado):

```bash
cd launcher
./gradlew testDebugUnitTest
```

Tests instrumentados: contrato de RetroArch (`RetroArchLaunchIntegrationTest`), FileProvider, biblioteca, aviso de núcleo y descargas (`DownloadsInstrumentedTest`). Requieren dispositivo o emulador conectado:

```bash
./gradlew connectedDebugAndroidTest
```

### Proveedores en línea (GC-5)

Para activar el proveedor de GitHub, copia `app/src/main/assets/providers.example.json`
como `app/src/main/assets/providers.json`, ajusta la lista `github` y recompila. Sin ese
archivo no se consulta ninguna red y el Game Center solo muestra la biblioteca local.
El botón **Ajustes → «Proveedores del catálogo»** valida el archivo incluido en el APK
(repositorios, sistemas y errores de sintaxis o duplicados).

Para ejecutar la consulta real que usó la evidencia de GC-5 (consume peticiones de
la API pública):

```bash
cd launcher
BYNEX_LIVE_GITHUB=1 ./gradlew testDebugUnitTest --tests org.bynex.retro.GitHubLiveTest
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
- El lanzamiento de Spacegulls funciona desde 0.2.4-saf, pero la concesión SAF es por carpeta: el resto de sistemas necesita abrir su carpeta una vez en RetroArch. Los controles táctiles siguen sin confirmación (MIUI bloquea `input`).
- Las descargas (GC-2) están probadas por pruebas JVM y en el dispositivo. El catálogo en línea ya puede venir del proveedor de GitHub (GC-5) además del alta manual (URL HTTPS + SHA-256), pero el repositorio debe declararlo el operador en `assets/providers.json` y ningún catálogo se incluye en el APK.
- La instalación GC-3 está cubierta por 11 pruebas JVM, pero la pantalla de descargas no se ha verificado en el Redmi 10: sin un servidor HTTPS real y sin dispositivo conectado no se ha recorrido añadir → descargar → instalar en pantalla. La copia de la carátula local solo funciona si el archivo de imagen ya está junto a la descarga o en un subdirectorio `covers/`; no hay scraping.
- MIUI vuelve a bloquear `adb install` con `INSTALL_FAILED_USER_RESTRICTED` cuando se desactiva «Instalar vía USB»; hay que reactivarlo en Opciones de desarrollador para instalar un APK nuevo.
- El permiso `MANAGE_EXTERNAL_STORAGE` es aceptable para una app instalada manualmente, pero no para Play Store.
- Hay favoritos, historial, carátulas locales y orden, pero no scraping ni perfiles por mando.
- Lemuroid **no acepta archivos por intent**: su manifest solo expone `ACTION_VIEW` para `lemuroid://<paquete>/play-game/id/<id>`, donde `id` es la clave de su base de datos interna. Por eso el fallback abre su pantalla principal para elegir la ROM allí. Para otros emuladores sí existe la pulsación larga → "Abrir con" (`content://`).
- Si no hay ninguno de los dos emuladores, se muestra un aviso.
- El selector muestra las apps que declaren `ACTION_VIEW` para el MIME del sistema; si ninguna, reintenta con `*/*`. Algunos emuladores solo aceptan rutas, no `content://`.
- El `root-path` del FileProvider expone cualquier ruta legible por la app (necesario para microSD); el provider no está exportado y solo concede lectura por intent.
- Suite JVM (197 pruebas) y CI que ejecuta `testDebugUnitTest` en cada push; las pruebas instrumentadas se lanzan a mano porque dependen del teléfono.
- El Game Center no incluye ningún catálogo en línea listo para usar: sin `assets/catalog.json` y `assets/providers.json` solo muestra las ROMs del dispositivo.
- El proveedor de GitHub (GC-5) se verificó contra `api.github.com` el 2026-12-08 con tres repositorios reales (MIT y GPL-2.0), incluida la comprobación del digest de una ROM descargada (`diagnostics/github-live-evidence-2026-12-08.md`). La prueba en vivo no corre por defecto: exige `BYNEX_LIVE_GITHUB=1`. Sin autenticación el límite real es de 60 peticiones por hora, así que el operador debe declarar pocos repositorios. El APK no incluye `providers.json` a propósito: quien compile decide qué repositorios consulta y responde de que sus licencias cubran los ROM.
- La pantalla del Game Center **no se ha recorrido en el Redmi 10**: el 2026-12-08 el teléfono estaba conectado (`21061119AL`, Android 13) pero MIUI rechazó la instalación (`INSTALL_FAILED_USER_RESTRICTED`) e impidió inyectar toques (`INJECT_EVENTS`), como ya ocurría en sesiones anteriores. La aceptación sigue pendiente de activar «Instalar vía USB» y «Depurar USB (Ajustes de seguridad)».
- La migración a SQLite no borra las preferencias de 0.2.x: siguen en disco como copia de seguridad, pero la app ya no las lee.
- Aceptación física parcial de 0.2.1-library-fix en el Redmi 10 (escaneo y filtro NES por registro); faltan las pulsaciones de UI y el lanzamiento real de Spacegulls: `diagnostics/sprint1-library-fix-evidence.md`.
- **Licencia Apache-2.0** (`LICENSE` en la raíz del repositorio, decisión del 2026-12-08). RetroArch sigue siendo GPLv3 y se distribuye aparte: el launcher no lo empaqueta ni enlaza su código.

---

## 6. Relación con el resto del proyecto

| Documento | Relación |
|---|---|
| `research/AOSP.md` §4.3 | Diseño mínimo del launcher |
| `reports/FEASIBILITY_REPORT.md` §5 | Arquitectura de Fase 1 |
| `docs/BENCHMARK_PROTOCOL.md` | Protocolo para medir lo que este launcher lanza |
| `docs/RECOVERY_PLAN.md` | Recuperación si una fase posterior falla |
