# Integración BYNEX Retro → RetroArch (Android)

**Ámbito:** contrato de lanzamiento directo de contenido en RetroArch 1.22.2 sobre
Android 13 / MIUI 14 (`selene`, Xiaomi Redmi 10, ARM64), sin root y sin tocar el
almacenamiento privado de RetroArch.

**Implementación:** `launcher/app/src/main/java/org/bynex/retro/RetroArchContract.kt`,
`EmulatorLauncher.kt`, `LaunchLog.kt`, `SettingsActivity.kt`.

---

## 1. Contrato verificado en el código fuente oficial

RetroArch para Android no tiene ejecutable: arranca como actividad y recibe sus
argumentos como extras del Intent (`docs.libretro.com/guides/cli-intro`):

```bash
am start -n com.retroarch/com.retroarch.browser.retroactivity.RetroActivityFuture \
  -e ROM "/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes" \
  -e LIBRETRO "/data/user/0/com.retroarch/cores/fceumm_libretro_android.so"
```

| Elemento | Valor |
|---|---|
| Componente | `com.retroarch.browser.retroactivity.RetroActivityFuture` (igual en los tres paquetes) |
| Paquetes | `com.retroarch`, `com.retroarch.aarch64`, `com.retroarch.ra32` |
| Extra `ROM` | **Ruta absoluta** del contenido |
| Extra `LIBRETRO` | **Ruta absoluta** del `.so` del núcleo |
| `CONFIGFILE` | Opcional. **No se envía** para respetar la configuración del usuario |

Hechos del código/manifiesto de 1.22.2 que condicionan el diseño:

1. **`LIBRETRO` es una ruta, no un nombre.** Un nombre suelto como
   `mesen_libretro_android.so` no es archivo ni ruta: RetroArch lo registra como
   `--libretro argument ... is not a file, core name or directory. Ignoring.`,
   se queda sin núcleo y en Android deja una **ventana negra** sin error visible
   (issue upstream #19357). Es exactamente el síntoma reportado.
2. **Solo se cargan núcleos de las carpetas propias de RetroArch.** Desde
   noviembre de 2026 se rechaza la forma `/data/data/<pkg>/...`; la forma
   `/data/user/0/<pkg>/...` sí se acepta (issue #20131). Por eso el valor
   predeterminado es `/data/user/0/<pkg>/cores`.
3. **No hay filtro `ACTION_VIEW` para ROMs.** El manifiesto de 1.22.2 solo expone
   la actividad principal y el proveedor de documentos. Un `content://` con
   "Abrir con" **no** abre RetroArch: para eso está la apertura manual (menú de
   RetroArch → Cargar contenido).
4. **`RetroActivityFuture` es `singleInstance` y exportada**, por lo que un
   Intent explícito desde otro launcher es el camino soportado.

---

## 2. Resolución de la ruta del núcleo

BYNEX **no puede leer** `/data/user/0/com.retroarch/...` de otra aplicación en
Android 11+ (ni con `MANAGE_EXTERNAL_STORAGE`). La ruta se resuelve sin acceder
a ese directorio:

| Prioridad | Origen | Cuándo |
|---|---|---|
| 1 | Ajustes → Carpeta de núcleos | El usuario la fija explícitamente |
| 2 | `libretro_directory` de un `retroarch.cfg` legible | Solo si es ruta absoluta |
| 3 | `/data/user/0/<paquete>/cores` | Predeterminado de RetroArch en Android |

`retroarch.cfg` se busca, en este orden, en:

- `/storage/emulated/0/Android/data/<pkg>/files/retroarch.cfg`
- `/sdcard/Android/data/<pkg>/files/retroarch.cfg`
- `/storage/emulated/0/RetroArch/retroarch.cfg`
- `/sdcard/RetroArch/retroarch.cfg`

Estado del núcleo (`CoreAvailability`):

| Estado | Significado | Acción del launcher |
|---|---|---|
| `PRESENT` | Carpeta legible y `.so` listado | Lanza |
| `MISSING` | Carpeta legible y `.so` ausente | **No lanza**: diálogo con diagnóstico y salidas manuales |
| `UNVERIFIED` | Carpeta no legible (caso normal en datos privados) | Lanza e informa del límite, una vez por núcleo |

Una carpeta indicada por el usuario que no existe se trata como `MISSING`; una
carpeta predeterminada no legible se trata como `UNVERIFIED` para no bloquear el
lanzamiento por una limitación de permisos.

---

## 3. Núcleos recomendados por sistema

| Sistema | Núcleo por defecto | Alternativas conocidas |
|---|---|---|
| NES | `fceumm_libretro_android.so` | `mesen`, `nestopia`, `quicknes` |
| SNES | `snes9x_libretro_android.so` | `snes9x2010`, `bsnes` |
| GB/GBC | `gambatte_libretro_android.so` | `sameboy` |
| GBA | `mgba_libretro_android.so` | `vba_next` |
| Mega Drive | `genesis_plus_gx_libretro_android.so` | `picodrive` |
| PS1 | `pcsx_rearmed_libretro_android.so` | `beetle_psx`, `swanstation` |
| N64 | `mupen64plus_next_libretro_android.so` | `parallel_n64` |
| NDS | `melonds_libretro_android.so` | `desmume` |
| PSP | `ppsspp_libretro_android.so` | — |
| Dreamcast | `flycast_libretro_android.so` | — |

No se asume que estén instalados ni que funcionen en `selene`: el diagnóstico los
marca como presentes, ausentes o no verificables. Cualquier sistema se puede
reasignar en **Ajustes → Núcleos de RetroArch por sistema**; el nombre se
normaliza a `*_libretro_android.so` (`fceumm`, `fceumm_libretro` y
`fceumm_libretro.so` producen el mismo archivo).

### Núcleo por juego

Además del núcleo por sistema, cada ROM puede usar uno distinto: pulsación larga
en la ROM → **Núcleo de este juego…**. Se guarda normalizado y solo para ese
archivo; dejarlo vacío o «Restaurar predeterminado» vuelve al núcleo del sistema.
La precedencia efectiva es:

```
núcleo por juego  >  núcleo del sistema  >  núcleo recomendado del enum
```

Los overrides se muestran en **Detalles** (`Núcleo: … (de este juego|del sistema)`),
se cuentan en el diagnóstico y se exportan/importan junto con la configuración
como `CORE_ROM_<n>=<ruta codificada>|<núcleo>` (la ruta va en el valor porque el
exportador escribe las claves en mayúsculas).

---

## 4. Estados de un lanzamiento (sin registrar éxitos falsos)

| Estado | Cómo se obtiene | Qué prueba |
|---|---|---|
| `INTENT_SENT` | `startActivity` no lanzó excepción | Solo que Android aceptó el Intent |
| `EMULATOR_OPENED` | BYNEX pasa a segundo plano en los 10 s siguientes | Señal de que el emulador abrió su ventana (heurística) |
| `RUN_UNCONFIRMED` | BYNEX vuelve a primer plano | No hay confirmación de ejecución |
| `RUN_CONFIRMED` | Botón «Confirmar ejecución» en Ajustes → Diagnóstico | Confirmación humana explícita |

Una ventana negra también cuenta como "emulador abierto", por eso BYNEX **nunca**
marca un juego como ejecutado por sí solo. El historial y el registro escriben
solo intentos.

El registro (`files/launch-diagnostics.log`, privado de la app, rotación a 64 KB)
contiene una línea por estado con: fecha, estado, emulador, paquete, sistema,
**nombre** de la ROM, núcleo, origen de la carpeta y disponibilidad. Nunca rutas
completas, cuentas ni identificadores del dispositivo.

---

## 5. Alternativas cuando el lanzamiento directo no está disponible

| Situación | Salida ofrecida |
|---|---|
| Núcleo ausente o nombre inválido | «Abrir RetroArch» + Ajustes + Cancelar (no se envía el Intent) |
| El Intent no se puede entregar | «Abrir RetroArch», «Abrir con», Cancelar |
| Emulador sin contrato de contenido (Lemuroid, PPSSPP, DuckStation) | Se abre su app y se avisa de que la ROM debe elegirse allí |
| RetroArch no instalado | Aviso + «Abrir con» + Ajustes de Android |

---

## 6. Diagnóstico en el dispositivo

Desde la app: **Ajustes → Diagnóstico de RetroArch** muestra paquete y versión
detectados, el núcleo resuelto por sistema con su carpeta y origen, la nota del
contrato y los últimos lanzamientos registrados.

Desde el PC (solo lectura salvo `-LaunchTest`):

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-retroarch.ps1 `
  -RomPath /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes

# Prueba de lanzamiento real, con logcat de RetroArch (requiere autorización)
powershell -ExecutionPolicy Bypass -File .\scripts\diagnose-retroarch.ps1 `
  -RomPath /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes -LaunchTest
```

Genera `diagnostics/retroarch-report.md` y `.json`. Busca en el logcat las
señales de la causa raíz: `is not a file, core name or directory`,
`Failed to open libretro core`, `No content, starting dummy core`,
`not found in the app's own folders`.

---

## 7. Compilar, instalar y validar

```bash
cd launcher
./gradlew testDebugUnitTest        # pruebas JVM (contrato, escaneo, biblioteca)
./gradlew assembleDebug            # APK de depuración
./gradlew assembleDebugAndroidTest # compila la prueba instrumentada

adb install -r app/build/outputs/apk/debug/app-debug.apk   # o scripts/install-launcher.ps1
adb shell am start -n org.bynex.retro/.MainActivity
```

Prueba instrumentada del contrato (requiere el dispositivo conectado):

```bash
cd launcher
./gradlew connectedDebugAndroidTest
```

Comprobación manual mínima de la aceptación física:

1. Abrir BYNEX → NES → *Spacegulls-1.1.nes*.
2. Confirmar imagen y sonido, mandos y regreso a BYNEX con Atrás/Salir.
3. Ajustes → Diagnóstico de RetroArch → «Confirmar ejecución».
4. Repetir con un núcleo no instalado y verificar el diálogo de diagnóstico.
5. Pulsación larga en una ROM → «Núcleo de este juego…» con otro núcleo del
   mismo sistema: solo ese juego debe cambiar (ver `docs/SYSTEM_TEST_MATRIX.md`).

---

## 8. Límites conocidos

- La existencia del `.so` solo se puede **probar** si la carpeta de núcleos es
  legible; en el caso normal queda `UNVERIFIED` y la confirmación final es visual.
- `RUN_CONFIRMED` depende de una persona: no hay API pública que demuestre que un
  juego está en ejecución.
- Los nombres de núcleos de terceros pueden cambiar entre versiones de RetroArch.
- La apertura manual requiere elegir la ROM dentro del menú de RetroArch.
