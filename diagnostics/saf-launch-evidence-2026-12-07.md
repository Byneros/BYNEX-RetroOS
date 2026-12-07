# Evidencia — pantalla negra de RetroArch resuelta con SAF

**Fecha:** 2026-12-07 · **Dispositivo:** Redmi 10 (`21061119AL`, `selene`), Android 13 (SDK 33), arm64-v8a
**APK probado:** `org.bynex.retro` `0.2.4-saf` (versionCode 6)
**RetroArch:** `com.retroarch` 1.22.2 (2026-10-30)
**Juego de aceptación:** `/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes`
**Núcleo:** `/data/user/0/com.retroarch/cores/fceumm_libretro_android.so`

---

## 1. Causa raíz (nueva, medida en el dispositivo)

RetroArch 1.22.2 **no solicita ningún permiso de almacenamiento**. Su manifiesto
solo declara `INTERNET`, `REORDER_TASKS`, `VIBRATE`, `FOREGROUND_SERVICE`,
`FOREGROUND_SERVICE_DATA_SYNC` y un permiso propio. No hay
`READ_EXTERNAL_STORAGE`, `READ_MEDIA_*` ni `MANAGE_EXTERNAL_STORAGE`.

En Android 11+ eso significa que RetroArch **solo puede leer contenido a través
de SAF**, con una concesión por carpeta que el usuario otorga en su propio
selector de archivos. Una ruta absoluta recibida en el extra `ROM` no es
accesible y la actividad queda en negro.

Evidencia directa:

| Comprobación | Resultado |
|---|---|
| `dumpsys package com.retroarch` → permisos solicitados | sin permisos de almacenamiento |
| `appops get com.retroarch MANAGE_EXTERNAL_STORAGE` | `default` (no concedido; tampoco declarado) |
| `content_history.lpl` | contiene `saf://content:…tree/primary%3ABYNEX%2FROMs%2Fnes/Spacegulls-1.1.nes` con `core_path` FCEUmm |
| Carpetas `saves/FCEUmm`, `states/FCEUmm`, `config/FCEUmm/FCEUmm.opt` | FCEUmm sí está instalado y ya se ejecutó |
| Intent con `ROM=/storage/emulated/0/…/Spacegulls-1.1.nes` | pantalla negra (`10-launch-intent-ruta.png`, 15 KB) |
| Intent con `ROM=saf://content:%2F%2F…%2Fnes/Spacegulls-1.1.nes` | título del juego (`11-launch-saf-uri.png`, 115 KB) |
| Intent con raíz SAF padre `primary:BYNEX/ROMs` | negro (`13-saf-roms-parent.png`) |
| Intent con raíz SAF `primary:` | negro (`14-saf-primary-root.png`) |

La concesión es **por carpeta**: solo `primary:BYNEX/ROMs/nes` funciona. Las
raíces padre no heredan permiso, así que cada carpeta de sistema debe abrirse
una vez en RetroArch para el lanzamiento automático.

## 2. Corrección aplicada

`RetroArchSaf.kt` (nuevo) recupera las raíces concedidas desde las listas de
reproducción de RetroArch (`Android/media/com.retroarch/RetroArch/playlists`,
legibles por BYNEX), las traduce a rutas de archivo y construye la ruta
`saf://` exacta que RetroArch acepta.

`EmulatorLauncher` ahora:

1. resuelve la raíz SAF que cubre la ROM (la más específica);
2. envía `ROM` como `saf://…` cuando existe esa raíz;
3. conserva la ruta absoluta como respaldo y avisa en pantalla cuando no hay
   concesión SAF, en vez de abrir a ciegas una ventana negra.

Los Intent incluyen `FLAG_ACTIVITY_NEW_TASK` para poder lanzarse también desde
contextos que no son una `Activity`.

La codificación replica la de RetroArch: `%` → `%25`, `/` → `%2F`, `:` intacto.

## 3. Verificación ejecutada

| Prueba | Comando | Resultado |
|---|---|---|
| Suite JVM completa | `./gradlew testDebugUnitTest` | **66 pruebas, 0 fallos** (9 clases, incluye `RetroArchSafTest` con 11 casos) |
| Instrumentadas del arreglo | `am instrument -e class org.bynex.retro.SafLaunchInstrumentedTest` | **OK (2 tests)** |
| Lanzamiento desde el código de BYNEX | la prueba anterior llama a `EmulatorLauncher.launch` | `intentSent=true`, `romSaf=true`; RetroArch en primer plano |
| Imagen | `15-bynex-saf-launch.png` | juego renderizado en modo apaisado |
| Audio | `dumpsys audio` | `OpenSL ES AudioPlayer u/pid:10307/… state:started` (RetroArch) |
| Instalación | `adb install -r` | `Success`; `versionCode=6`, `versionName=0.2.4-saf` |

**SHA-256 del APK depurable:** `64bed4aa6a06355d5beb710ca50eb263d222f844711a6e7b02d7aecf4e75fd95`

## 4. Lo que esta evidencia NO afirma

- **Controles:** no verificados. MIUI bloquea `adb shell input` (`SecurityException:
  INJECT_EVENTS`); se ven los mandos en pantalla, pero no se probó una pulsación.
- **Regreso a BYNEX con el botón Atrás:** no se probó en esta sesión (el informe
  anterior lo daba por verificado).
- **Sonido escuchado:** se verificó un flujo de audio activo de RetroArch, no la
  percepción del usuario.
- **Otras consolas:** solo NES tiene concesión SAF. SNES, GBA, Mega Drive, PS1,
  etc. necesitan abrir una vez su carpeta en RetroArch; sin eso BYNEX avisa y
  cae en la ruta absoluta (negro esperado).
- **Rendimiento y matriz de sistemas:** sin benchmark ni matriz ejecutada.

## 5. Capturas

| Archivo | Qué muestra |
|---|---|
| `screens/10-launch-intent-ruta.png` | pantalla negra con ruta absoluta |
| `screens/11-launch-saf-uri.png` | Spacegulls «PRESS START» con `saf://` (adb) |
| `screens/13-saf-roms-parent.png`, `14-saf-primary-root.png` | raíces padre sin concesión → negro |
| `screens/15-bynex-saf-launch.png` | juego en marcha lanzado por el código de BYNEX |
