# Sprint 1 — Aceptación en el Redmi 10 (2026-11-25)

**Dispositivo:** Xiaomi Redmi 10 `21061119AL` (`selene`), Android 13, serial
`12f395970505`, ADB autorizado · **App:** `org.bynex.retro`
`0.2.1-library-fix` (`versionCode=3`) · **RetroArch:** 1.22.2 (`com.retroarch`)
· **Estación:** Windows + Git Bash, `adb` de los platform-tools del proyecto.

Capturas en `diagnostics/screens/`:

| Archivo | Qué muestra |
|---|---|
| `01-biblioteca-filtro-nes.png` | Biblioteca con filtro NES: «1 de 3 juegos visibles», Spacegulls visible |
| `02-retroarch-menu-sin-nucleo.png` | RetroArch abierto normalmente: «1.22.2 - Sin núcleo», menú funcional |
| `03-lanzamiento-pantalla-negra.png` | Lanzamiento de Spacegulls desde el contrato: pantalla negra con spinner |
| `04-biblioteca-0.2.2.png` | La biblioteca funciona igual tras actualizar el APK (versión 0.2.2) |
| `05-lanzamiento-tras-instalar-nucleo.png` | Pantalla negra persiste tras instalar FCEUmm (2026-11-25 15:46) |

---

## 1. Biblioteca: aceptación visual

| Comprobación | Resultado |
|---|---|
| El escaneo encuentra la ROM | **OK**: `SCAN_END status=READY`, `accepted=3` |
| Filtro NES muestra Spacegulls | **OK visual**: captura `01`, «1 de 3 juegos visibles · 0 favoritos · 0 duplicados», franja «Filtros activos: sistema NES» |
| «Todos» muestra 3 juegos | **No verificado visualmente** (ver §2 y `docs/MIUI_ACCEPTANCE_GUIDE.md`) |
| Búsqueda «zelda» sin resultados | **No verificado visualmente**; cubierto por `LibraryScanTest`/`RomQueryTest` en JVM |
| «Restablecer filtros» | **No verificado visualmente**; cubierto por JVM |
| «Actualizar biblioteca» | **OK por registro**: cada apertura produce `SCAN_START`/`SCAN_END` nuevos |
| Diagnóstico de biblioteca en Ajustes | **No verificado en pantalla**; el equivalente por ADB (`diagnose-library.ps1`) sí |

## 2. Por qué no se completaron las pulsaciones

- MIUI 14 bloquea la inyección de eventos de `adb shell input` sin la opción
  **Ajustes de desarrollador → Depuración USB (Ajustes de seguridad)**:
  `SecurityException: Injecting input events requires the caller ... INJECT_EVENTS`.
- Se intentó una prueba instrumentada que invoca directamente las vistas reales.
  La app respondió a los primeros pasos, pero `ActivityScenario.onActivity`
  quedó bloqueado en cuanto RetroArch pasó a primer plano, y no hay una forma
  fiable de continuar desde ahí. La prueba se retiró para no dejar un test
  inestable en el repositorio.
- Conclusión: no se simula ningún resultado. Lo marcado como «no verificado
  visualmente» sigue pendiente de una sesión con toques disponibles.

## 3. Lanzamiento de Spacegulls: **falla con pantalla negra**

Secuencia ejecutada (sin root, sin cambios permanentes):

```bash
adb shell am force-stop com.retroarch
adb shell am start -W -n com.retroarch/com.retroarch.browser.retroactivity.RetroActivityFuture \
  -e ROM /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes \
  -e LIBRETRO /data/user/0/com.retroarch/cores/fceumm_libretro_android.so
```

Resultado real:

| t | Actividad en primer plano | Captura |
|---|---|---|
| 5 s | RetroArch (`RetroActivityFuture`) | negro + spinner |
| 15 s | RetroArch | negro + spinner (`03`) |
| 25 s | RetroArch | negro + spinner |

- El Intent se entrega: `Status: ok`, `LaunchState: COLD`.
- El registro de BYNEX confirma el intento:
  `stage=INTENT_SENT` y `stage=EMULATOR_OPENED` para
  `rom=Spacegulls-1.1.nes`, `core_available=UNVERIFIED`.
- En un primer lanzamiento MIUI llegó a matar el proceso
  (`ProcessSceneCleaner: SwipeUpClean`, actividad «not responsive»); en los
  siguientes RetroArch permaneció vivo pero sin imagen.
- Abrir RetroArch **sin** ROM funciona: menú completo y «1.22.2 - Sin núcleo»
  (`02`). Por tanto no es un fallo de vídeo de RetroArch en el dispositivo.
- Repetir el lanzamiento pasando el núcleo por nombre (`-e LIBRETRO fceumm`)
  produce la misma pantalla negra.

**Conclusión más probable:** RetroArch no tiene el núcleo FCEUmm instalado en
`/data/user/0/com.retroarch/cores` (o no puede cargarlo) y, al no encontrarlo,
queda en negro en vez de mostrar un error. BYNEX ya marca ese núcleo como
`UNVERIFIED` y avisa con un Toast, pero no puede leer la carpeta privada de
RetroArch (build no depurable; `run-as` denegado) ni demostrar que falte.

**Criterio del Sprint 1 «Spacegulls sin pantalla negra»: NO CUMPLIDO.**

### Reintento tras el aviso del núcleo

El 2026-11-25 a las 15:33 se repitió el lanzamiento (mismo contrato) para
comprobar si FCEUmm ya estaba instalado: a 6, 12 y 20 s la pantalla siguió
negra, con RetroArch vivo y en primer plano. No hay evidencia de que el núcleo
se haya descargado todavía; el reintento debe repetirse después de instalarlo
desde el Actualizador en línea.

### Siguiente paso necesario (manual, en el teléfono)

1. Abrir RetroArch → **Actualizador en línea** → **Descargar núcleos** →
   `Nintendo - NES / Famicom (FCEUmm)`.
2. Volver a BYNEX → filtro NES → abrir Spacegulls.
3. Si sigue en negro con el núcleo instalado, el problema está en el contrato
   `LIBRETRO` y hay que revisar el valor exacto que espera RetroArch 1.22.2
   (ruta frente a nombre, y carpeta de núcleos configurada).

## 4. Correcciones de herramientas hechas durante esta sesión

En `scripts/diagnose-retroarch.ps1`:

- El informe no se generaba (`Los tipos de argumentos no coinciden`): `@($lista)`
  sobre un `List[object]` dentro de `[ordered]@{}` falla en PowerShell 5.1. Se
  usa `$checks.ToArray()`.
- `activity_exported` daba falso negativo porque `cmd package resolve-activity`
  abrevia el paquete (`com.retroarch/.browser...`). Ahora se compara con
  `com.retroarch/` y `RetroActivityFuture`.
- `topResumedActivity` y el logcat se parseaban sin unir las líneas del array;
  ahora se unen antes de dividir.
- Un logcat vacío ya no se interpreta como «sin errores»: se marca
  `core_loaded: fail` y `retroarch_logcat: warn` con un hallazgo explícito.

En `scripts/diagnose-library.ps1` (sesión anterior del mismo día): filtrado de
logcat sin `-t`, aislamiento por PID del último `SCAN_START`, `-LaunchApp` con
`force-stop`, extensiones por carpeta y conclusiones condicionadas a evidencia.

## 5. Reproducción

```bash
adb devices                                   # 12f395970505 device
powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-library.ps1 -LaunchApp
adb exec-out screencap -p > diagnostics/screens/01-biblioteca-filtro-nes.png
adb shell monkey -p com.retroarch -c android.intent.category.LAUNCHER 1
adb exec-out screencap -p > diagnostics/screens/02-retroarch-menu-sin-nucleo.png
powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-retroarch.ps1 \
  -RomPath /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes -LaunchTest
adb exec-out screencap -p > diagnostics/screens/03-lanzamiento-pantalla-negra.png
```

## 6. Limitaciones declaradas

- No se puede ver el interior de `/data/user/0/com.retroarch` sin root; la
  ausencia del núcleo es la hipótesis con más evidencia, no una certeza.
- No se registró logcat interno de RetroArch: la build no escribe log y
  `log_to_file` no produjo archivo (la configuración se restauró después).
- La aceptación de «Todos», búsqueda, reinicio de filtros y diagnóstico en
  pantalla sigue pendiente de toques disponibles.

## 7. Launcher 0.2.2-core-warning (aviso previo del núcleo)

Tras reproducir la pantalla negra se cambió el comportamiento del launcher para
no enviar el Intent a ciegas cuando el núcleo está `UNVERIFIED`:

- `EmulatorLauncher.unverifiedCore()` resuelve el núcleo **sin lanzar nada**.
- Antes de abrir un juego, si el núcleo no se puede verificar y el usuario no lo
  ha aceptado para ese núcleo, aparece **«Núcleo sin verificar»** con el nombre,
  la carpeta privada y tres salidas: **Abrir igualmente**, **Abrir RetroArch**
  (para usar el Actualizador en línea) y **Cancelar**.
- «Abrir igualmente» guarda la marca `core_ack_unverified_<núcleo>`: el aviso no
  se repite para ese núcleo, pero sí para otro distinto.
- Se eliminó el Toast redundante que salía después de lanzar.

**Versión:** `0.2.2-core-warning`, `versionCode=4`. Compilación real:
`BUILD SUCCESSFUL`; 55 pruebas JVM en verde; APK instalado en el Redmi 10
(`versionCode=4` confirmado con `dumpsys package`).

**Verificación en dispositivo: bloqueada.** MIUI rechazó la instalación del APK
de test (`INSTALL_FAILED_USER_RESTRICTED: Install canceled by user`), así que
`CoreWarningInstrumentedTest` (preflight + marca del aviso) **no se ejecutó**.
El diálogo tampoco se pudo abrir sin toques. Queda pendiente con
`docs/MIUI_ACCEPTANCE_GUIDE.md`.

**Lo que sí está verificado:** compila, las 55 pruebas JVM pasan, el APK se
instala y la app sigue arrancando/escaneando con `versionCode=4`
(`SCAN_END status=READY accepted=3`, filtro NES → 1; captura
`screens/04-biblioteca-0.2.2.png`). El comportamiento del diálogo es lo único
no comprobado en pantalla.

## 8. Núcleo instalado y revisión del aviso (0.2.3-core-check)

### Reintento con FCEUmm instalado

El 2026-11-25 (15:46) se lanzó Spacegulls con el núcleo supuestamente instalado
desde el Actualizador en línea. Resultado: **pantalla negra a los 8 s**
(`screens/05-lanzamiento-tras-instalar-nucleo.png`), con RetroArch en primer
plano. Se probaron las tres formas del extra:

| `LIBRETRO` enviado | Resultado |
|---|---|
| `/data/user/0/com.retroarch/cores/fceumm_libretro_android.so` | pantalla negra |
| `fceumm_libretro_android.so` (nombre de archivo) | pantalla negra |
| `fceumm` (nombre corto) | pantalla negra |
| sin extra | no abre contenido: queda la vista de recientes |

Conclusión provisional: o el núcleo no quedó realmente instalado en
`/data/user/0/com.retroarch/cores`, o RetroArch 1.22.2 no carga contenido NES en
este dispositivo con el driver GL. No se pudo seguir: el teléfono dejó de
aparecer en `adb devices` durante la sesión (probable reinicio/desconexión USB)
y no volvió a conectarse.

### Cambios en 0.2.3-core-check (`versionCode=5`)

1. **El aviso no interrumpe un núcleo ya confirmado.** Al confirmar una
   ejecución en Ajustes → Diagnóstico de RetroArch, BYNEX marca ese núcleo como
   bueno (`core_ack_unverified_<núcleo>`). A partir de ahí no vuelve a preguntar,
   porque un juego confirmado por el usuario es evidencia de que el núcleo
   funciona. El aviso sigue apareciendo una sola vez por núcleo no confirmado, y
   nunca si la disponibilidad es `PRESENT`.
2. **Comprobación de núcleo en Ajustes.** Nuevo botón
   **«Comprobar núcleo NES (FCEUmm)»** que muestra:
   - archivo de núcleo configurado;
   - estado real: instalado y verificable, no encontrado, o no verificable con
     la carpeta privada que usa RetroArch;
   - pasos concretos para instalarlo (Actualizador en línea → Descargar núcleos →
     «Nintendo - NES / Famicom (FCEUmm)»);
   - botón **Abrir RetroArch** para ir directo al actualizador.

### Verificación

| Comprobación | Estado |
|---|---|
| Compilación `0.2.3-core-check` | **OK**: `BUILD SUCCESSFUL` |
| 55 pruebas unitarias JVM | **OK** |
| APK generado | **OK**: 2 172 384 bytes, `versionCode=5` |
| Instalación en el dispositivo | Los comandos `adb install` devolvieron `Success` antes de perderse la conexión; la versión instalada no se pudo reconfirmar |
| `CoreWarningInstrumentedTest` | **No ejecutada**: el dispositivo desapareció de ADB justo después de instalar los APK |
| Diálogo «Núcleo sin verificar» y botón de Ajustes | **No verificados en pantalla** por la desconexión |

Pendiente al reconectar: ejecutar `CoreWarningInstrumentedTest`, abrir el botón
de comprobación y el diálogo, y repetir el lanzamiento con un núcleo cuya
instalación pueda confirmarse.
