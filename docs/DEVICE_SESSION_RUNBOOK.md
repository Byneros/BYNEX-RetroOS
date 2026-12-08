# Runbook: sesión única con el Redmi 10 (`selene`)

**Objetivo:** cerrar en una sola sesión con el teléfono desconectado de todo lo
que quedó pendiente de verificación: aceptación de UI de la biblioteca
(S1.1-1), controles táctiles (S1-10), SAF de los sistemas restantes (S1-11),
pruebas instrumentadas (S1-7, S1.1-2) y el recorrido real de la migración a
SQLite (GC-4).

**Duración estimada:** 60–90 min, de los cuales ~25 son comandos y el resto
pulsaciones y capturas.

**No hace falta root, ni desbloquear el bootloader, ni instalar nada fuera del
teléfono.** Todos los comandos se ejecutan en bash (Git Bash en Windows) desde
la raíz del repositorio.

Evidencia de salida: una carpeta `diagnostics/device-session-<fecha>/` con los
archivos de `am instrument`, las capturas y un `resumen.md` que marque cada
criterio. La sesión no se considera cerrada hasta que ese resumen exista.

---

## 0. Antes de tocar el teléfono

| Comprobación | Comando | Esperado |
|---|---|---|
| Hay un dispositivo autorizado | `adb devices` | `21061119AL	device` (no `unauthorized`) |
| La app está instalada y es la 0.2.7 | `adb shell dumpsys package org.bynex.retro \| grep versionName` | `versionName=0.2.7-gc4-database` |
| Almacenamiento accesible | `adb shell ls /storage/emulated/0/roms/nes` | `Spacegulls-1.1.nes` (u homólogo) |

Crear la carpeta de evidencia:

```bash
FECHA=$(date +%F)
mkdir -p diagnostics/device-session-$FECHA/screens
```

## 1. Desbloquear la inyección de eventos (S1-1)

Seguir `docs/MIUI_ACCEPTANCE_GUIDE.md` §1: **Depurar USB (Ajustes de
seguridad)** e **Instalar vía USB** activados, pantalla desbloqueada.

```bash
adb shell svc power stayon usb
adb shell input keyevent KEYCODE_WAKEUP
adb shell input tap 540 1200
```

Si no hay `SecurityException`, S1-1 está cumplido. Guardar la salida:

```bash
adb shell input tap 540 1200 2>&1 | tee diagnostics/device-session-$FECHA/s1-1-input.txt
```

Si aparece `INJECT_EVENTS`, la sesión puede seguir con pulsaciones humanas: los
pasos 4 y 5 se hacen a mano y la captura es la evidencia.

## 2. Instalar los APK y ejecutar las instrumentadas (S1-7, S1.1-2)

```bash
cd launcher
./gradlew installDebug installDebugAndroidTest
```

Clases y métodos actuales (25 en total):

| Clase | Métodos | Qué demuestra |
|---|---|---|
| `FileProviderTest` | 3 | `content://` del selector «Abrir con» |
| `RetroArchLaunchIntegrationTest` | 2 | Intent explícito y extras `ROM`/`LIBRETRO` |
| `SafLaunchInstrumentedTest` | 2 | Ruta `saf://` y previsualización de SAF |
| `CoreWarningInstrumentedTest` | 2 | Aviso de núcleo no verificado y su marca |
| `LibraryScanInstrumentedTest` | 2 | Escaneo contra la carpeta real de ROMs |
| `LibrarySearchInstrumentedTest` | 1 | Búsqueda con el catálogo del dispositivo |
| `DownloadsInstrumentedTest` | 2 | Pausa/reanudación y `.part` en `Download/` |
| `LibraryInstallInstrumentedTest` | 6 | Instalación GC-3 sobre almacenamiento real |
| `DatabaseMigrationInstrumentedTest` | 5 | Migración de preferencias a `bynex.db` |

Ejecutar una por una (una caída no arrastra a las demás) y guardar la salida:

```bash
cd ..
for CLASE in FileProviderTest RetroArchLaunchIntegrationTest SafLaunchInstrumentedTest \
             CoreWarningInstrumentedTest LibraryScanInstrumentedTest LibrarySearchInstrumentedTest \
             DownloadsInstrumentedTest LibraryInstallInstrumentedTest DatabaseMigrationInstrumentedTest; do
  echo "== $CLASE"
  adb shell am instrument -w -e class org.bynex.retro.$CLASE \
    org.bynex.retro.test/androidx.test.runner.AndroidJUnitRunner \
    | tee diagnostics/device-session-$FECHA/am-$CLASE.txt
done
```

Criterio de aceptación: cada archivo termina en `OK (n tests)` con `n` igual a
la tabla anterior. Un `FAILURES` se anota como defecto real con su traza; no se
reintenta en bucle hasta que pase.

`DownloadsInstrumentedTest` y `LibraryInstallInstrumentedTest` escriben en
`/storage/emulated/0/Download/BYNEX/…`. Es normal que queden restos; se borran
al final (§7).

## 3. Recorrido real de la migración GC-4 (opcional pero recomendado)

La migración automática solo se puede ver si antes existen datos de 0.2.x.
Receta con la versión anterior:

```bash
git worktree add ../bynex-0.2.6 a572681
cd ../bynex-0.2.6/launcher && ./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Abrir la app, conceder acceso a archivos, elegir un favorito y lanzar una ROM
(eso crea `bynex_retro`, `bynex_library`, `bynex_installed`, `bynex_downloads`).
Volver al árbol principal e instalar 0.2.7:

```bash
cd ../../BYNEX-RetroOS/launcher && ./gradlew installDebug
adb shell pm clear org.bynex.retro   # solo si se quiere empezar de cero; NO tras la migración
```

Abrir 0.2.7 y comprobar que los favoritos, el historial, los ajustes y la cola
siguen ahí. Evidencia:

```bash
adb shell run-as org.bynex.retro ls databases
adb exec-out run-as org.bynex.retro cat databases/bynex.db > diagnostics/device-session-$FECHA/bynex.db
adb shell run-as org.bynex.retro cat shared_prefs/bynex_retro.xml > diagnostics/device-session-$FECHA/prefs-0.2.6.xml
```

(con `sqlite3` local: `sqlite3 diagnostics/device-session-$FECHA/bynex.db "select key,type from settings group by type;"`)

Los `shared_prefs` deben seguir existiendo: son la copia de seguridad.

Al terminar, quitar el worktree: `git worktree remove ../bynex-0.2.6`.

## 4. Aceptación de UI de la biblioteca (S1.1-1)

Seguir `docs/MIUI_ACCEPTANCE_GUIDE.md` §3 pasos 2–6 y capturar:

```bash
adb exec-out screencap -p > diagnostics/device-session-$FECHA/screens/10-todos.png
adb exec-out screencap -p > diagnostics/device-session-$FECHA/screens/11-busqueda-zelda.png
adb exec-out screencap -p > diagnostics/device-session-$FECHA/screens/12-restablecido.png
```

Además, el aviso y el botón de núcleo (S1-8):

```bash
adb exec-out screencap -p > diagnostics/device-session-$FECHA/screens/13-aviso-nucleo.png
adb exec-out screencap -p > diagnostics/device-session-$FECHA/screens/14-boton-nucleo.png
adb shell run-as org.bynex.retro ls databases   # la marca core_ack_* vive en settings
```

## 5. Controles, SAF y matriz (S1-10, S1-11, S1-5)

1. Abrir Spacegulls desde BYNEX; en cuanto se vea el título, pulsar Start,
   dirección y un botón. Cada estado, a captura:

```bash
adb exec-out screencap -p > diagnostics/device-session-$FECHA/screens/17-juego-titulo.png
```

   Si `input` funciona, se puede automatizar el toque; si no, pulsación humana y
   captura. Criterio: la imagen avanza de título a juego.

2. Para cada sistema que falte, abrir en RetroArch → **Cargar contenido** la
   carpeta una vez (concede SAF por carpeta) y volver a lanzar desde BYNEX. Con
   las seis filas, `scripts/test-matrix.ps1 -Execute` completa
   `diagnostics/system-matrix-report.md`.

3. Audio y foco, como en la evidencia de SAF:

```bash
adb shell dumpsys audio | grep -i "state:" | head -5
adb shell dumpsys activity activities | grep -i "mResumedActivity"
```

## 6. Benchmark, solo si hay juego jugable (S1-6)

No se arranca hasta que el paso 5 muestre un juego en pantalla. Protocolo en
`docs/BENCHMARK_PROTOCOL.md`; salida esperada `diagnostics/bench-<fecha>-<sistema>-r1.json`
y, al final, `scripts/aggregate-benchmarks.ps1` sobre `diagnostics/bench-summary.md`.

## 7. Cierre y limpieza

```bash
adb logcat -d -s BYNEX_SCAN:V > diagnostics/device-session-$FECHA/logcat-scan.txt
adb shell run-as org.bynex.retro cat files/launch-diagnostics.log > diagnostics/device-session-$FECHA/launch-diagnostics.log
adb shell rm -rf /storage/emulated/0/Download/BYNEX
```

Escribir `diagnostics/device-session-<fecha>/resumen.md` con esta tabla
rellenada (un criterio = una fila; si no se pudo, «no verificado» y por qué):

| Criterio | Tarea | Evidencia | Resultado |
|---|---|---|---|
| `input tap` sin `SecurityException` | S1-1 | `s1-1-input.txt` | |
| 25/25 instrumentadas en verde | S1-7, S1.1-2 | `am-*.txt` | |
| Favoritos y ajustes sobreviven a 0.2.7 | GC-4 | `bynex.db`, capturas | |
| «Todos» = 3 de 3, búsqueda y restablecer | S1.1-1 | `screens/10..12` | |
| Aviso de núcleo y botón «Comprobar núcleo NES» | S1-8 | `screens/13..14` | |
| El juego responde a una pulsación | S1-10 | `screens/17` | |
| Los seis sistemas lanzan sin aviso de SAF | S1-11, S1-5 | `system-matrix-report.md` | |

Después, actualizar `docs/SPRINT_STATUS_REPORT.md` (§3 y §4) con los porcentajes
recalculados sobre esa tabla, y `launcher/README.md` §5 con lo que se haya
verificado.

## 8. Problemas conocidos

| Síntoma | Causa | Qué hacer |
|---|---|---|
| `INSTALL_FAILED_USER_RESTRICTED` | «Instalar vía USB» desactivado | Reactivarlo en Opciones de desarrollador |
| `SecurityException: INJECT_EVENTS` | «Depurar USB (Ajustes de seguridad)» no activo o MIUI lo revierte | Reactivar; si no, pulsar a mano |
| `no devices/emulators found` | Cable/ADB | `adb kill-server && adb devices`, aceptar la huella |
| Pantalla negra en RetroArch | RetroArch sin SAF de esa carpeta | Abrir la carpeta una vez en RetroArch (§5.2) |
| `bynex.db` no existe tras 0.2.7 | `run-as` sobre build no depurable o la app no se abrió | Abrir la app una vez; usar `installDebug` |
| Los tests de descarga fallan por red | Sin servidor local o sin `127.0.0.1` en cleartext debug | Usar `installDebug`; revisar `network_security_config` de debug |
