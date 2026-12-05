# Informe de causa raíz — biblioteca vacía pese a tener Spacegulls en el dispositivo

**Fecha:** 2026-11-25 · **Versión analizada:** BYNEX Retro 0.2.0-retroarch-contract
(`versionCode` 2) · **Corrección propuesta:** 0.2.1-library-fix (`versionCode` 3) ·
**Dispositivo de referencia:** Xiaomi Redmi 10 `selene`, Android 13 / MIUI 14.

**Clasificación:** defecto de la máquina de estados de la biblioteca en el
launcher. No se ha demostrado que sea un problema de permisos, ni de MIUI, ni de
la ROM, ni de la integración con RetroArch.

> Este informe distingue **hechos verificados en este repositorio** (código y
> pruebas ejecutadas) de **hipótesis que solo el dispositivo puede confirmar**.
> No se ha dispuesto de logcat ni de acceso al Redmi 10 en esta sesión; el
> apartado 8 declara exactamente qué queda sin verificar.

---

## 1. Evidencia de partida

Datos aportados por el usuario, verificados con ADB antes del cambio:

| Dato | Valor | Implicación |
|---|---|---|
| ROM | `/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes`, 65 552 B | El archivo existe |
| SHA256 | Igual en PC y teléfono | El archivo no está corrupto ni truncado |
| `rom_root` | `/storage/emulated/0/BYNEX/ROMs` | La ruta configurada apunta a la carpeta correcta |
| `scan_depth` | `0` | El archivo está en el primer nivel: debe encontrarse |
| `system_filter` | `NES` | El juego pertenece a NES: no debería ocultarse |
| `favorites_only` | `false` | El filtro de favoritos no lo oculta |
| `MANAGE_EXTERNAL_STORAGE` | Declarado + app-op a nivel UID `allow` | Indicio de concesión, no prueba de acceso efectivo |
| `run-as ... ls` | `Permission denied` | No concluyente sobre el proceso real de BYNEX |
| UI | «0 juegos · 0 favoritos · 0 duplicados» y «Ningún juego coincide con la búsqueda o los filtros» | Ver §3 |

## 2. Método

1. Auditoría estática de `RomScanner.kt`, `RetroSystem.kt`, `MainActivity.kt`,
   `Settings.kt`, `SettingsActivity.kt`, `AndroidManifest.xml` y las pruebas.
2. Reproducción del cálculo de la biblioteca en la JVM con las preferencias
   reales (`root=…/ROMs`, `depth=0`, `system=NES`, `favoritesOnly=false`,
   `text=""`) y un `nes/Spacegulls-1.1.nes` real. Resultado: **la ROM se
   detecta y el filtro la muestra**. Queda registrado como prueba en
   `LibraryScanTest.una unica ROM nes se detecta en profundidad 0…` y
   `LibraryScanTest.un filtro NES restaurado sigue mostrando Spacegulls`.
3. Análisis de los caminos que pueden producir una lista vacía con el mensaje
   mostrado.

## 3. Qué se puede deducir del mensaje exacto

En 0.2.0 los mensajes de vacío se elegían así:

```kotlin
val noMatches = scan.roms.isNotEmpty() && visibleRoms.isEmpty()
empty.text = when {
    rootPath.isBlank() -> no_folder
    noMatches          -> no_results     // «Ningún juego coincide…»
    else               -> no_roms        // «No se encontraron ROMs en %s»
}
```

`no_results` **solo** puede mostrarse si el escáner encontró al menos una ROM y
el filtrado posterior dejó la lista a cero. Es decir: el problema no es «no se
leyó ningún archivo», sino «se leyeron archivos y no quedó ninguno visible».

Con las preferencias reportadas, el filtrado **no puede** ocultar Spacegulls
(probado en JVM). Por tanto, solo hay dos explicaciones consistentes con toda la
evidencia:

### Hipótesis A — un filtro no persistido (texto de búsqueda restaurado)

`search_view` es un `EditText` sin `saveEnabled="false"`. Android guarda su
texto en el estado de instancia de la actividad y lo **restaura** tras muerte de
proceso o recreación de la tarea (`onRestoreInstanceState`, después de
`onCreate`). Ese texto:

- no aparece en `SharedPreferences` → encaja con que `system_filter=NES`,
  `favorites_only=false` y `scan_depth=0` se vean correctos desde ADB;
- se aplica en cada `applyQuery()` → `visibleRoms` vacío;
- hace que se muestre exactamente `no_results`.

En MIUI 14 con 3,6 GB de RAM, matar y restaurar el launcher es habitual, así que
el escenario es realista. Queda **confirmado o descartado** por el registro
`stage=FILTER … search="…"`.

### Hipótesis B — el escaneo no incluyó la carpeta `nes`

El escáner recorre `root/<sistema>` y asigna el sistema **por la carpeta
recorrida**. Si `nes/` no se pudo listar (o su ruta efectiva era otra) pero sí
había archivos en cualquier otra carpeta de sistema, `scan.roms` contiene esas
otras ROMs y el filtro `NES` deja la lista vacía → también `no_results`, también
0/0/0. La carpeta ilegible se contaba solo como «carpetas ilegibles» en el
resumen y no se distinguía de una biblioteca vacía.

## 4. Causa raíz (común a ambas)

**La biblioteca no tenía una máquina de estados.** El resultado del escaneo se
colapsaba a una lista de ROMs y un texto de vacío elegido *a partir de la lista
filtrada*, sin registrar ni exponer:

- si la raíz existía, era carpeta o era legible;
- si `listFiles()` había devuelto `null` (bloqueo de acceso real);
- qué carpetas de sistema se habían encontrado;
- qué archivos se habían rechazado y por qué;
- cuántas ROMs había **antes** y **después** de filtrar;
- si había filtros activos.

A eso se suman tres defectos que hacían el estado irrecuperable desde la UI:

| # | Defecto | Efecto |
|---|---|---|
| 1 | No existía «Actualizar biblioteca» | El único escaneo posible era al arrancar/reanudar; si ocurría antes de que MIUI concediera acceso, la lista quedaba vacía hasta reiniciar la app |
| 2 | No existía «Restablecer filtros» ni indicador de filtros | Un filtro oculto (texto restaurado, sistema, favoritos) no tenía salida evidente |
| 3 | `RomScanner` descartaba en silencio | `!root.isDirectory` o una ruta canónica no resoluble devolvían lista vacía sin motivo; se confundían «carpeta inexistente», «sin permiso», «sin carpetas de sistema» y «biblioteca vacía» |
| 4 | Dos escaneos en el arranque | `onCreate` y `onResume` lanzaban escaneo; el contador de generación descartaba el primero, pero no impedía el trabajo duplicado ni protegía los avisos de error |
| 5 | `currentSort()` sin guarda | `SortOrder.entries[spinner.selectedItemPosition]` lanza `IndexOutOfBounds` si el spinner aún no tiene selección (`-1`) |

**Corrección de fondo:** convertir el escaneo en un resultado tipado con
diagnóstico (`ScanDiagnostics`), hacer visible cada estado en la interfaz y
ofrecer reintento y restablecimiento sin reiniciar la app ni borrar datos.

## 5. Correcciones aplicadas

| Archivo | Cambio |
|---|---|
| `RomScanner.kt` | `ScanStatus` (`ROOT_NOT_CONFIGURED`, `ROOT_MISSING`, `ROOT_NOT_DIRECTORY`, `ROOT_UNREADABLE`, `NO_SYSTEM_FOLDERS`, `EMPTY_LIBRARY`, `READY`), `RejectReason` (`HIDDEN`, `NOT_A_FILE`, `EXTENSION`, `OUTSIDE_ROOT`, `CANONICAL_FAILED`, `LIMIT`) y `ScanDiagnostics` (raíz, canónica, legibilidad, sistemas, vistos/aceptados/rechazados, inaccesibles, duración, error). `DirectoryLister` inyectable para probar `listFiles()` nulo. Se mantiene la validación de rutas canónicas |
| `ScanLog.kt` | Etiqueta `BYNEX_SCAN`: `SCAN_START`, `STORAGE isExternalStorageManager`, `SCAN_END status/exists/readable/canonical`, `SYSTEMS`, `REJECTED reason`, `INACCESSIBLE`, `FILTER before/after`, `DURATION`, `SCAN_ERROR`. Sin contenido de ROMs y solo nombres dentro de la carpeta de biblioteca |
| `MainActivity.kt` | Botones «Actualizar» y «Restablecer»; indicador de escaneo; «N de M juegos visibles»; franja de filtros activos; mensajes distintos por estado; botón contextual («Permitir acceso a todos los archivos» / «Restablecer filtros» / «Actualizar»); reescaneo al volver de Ajustes solo si cambió raíz o profundidad; `ScanGeneration` para descartar resultados obsoletos; guarda en `currentSort()` |
| `ScanGeneration.kt` | Guarda de generación aislada y probada |
| `Settings.kt` | `scanSignature()` = raíz + profundidad, para decidir el reescaneo |
| `SettingsActivity.kt` | «Diagnóstico de biblioteca»: existencia, tipo, legibilidad, ruta canónica, `isExternalStorageManager`, estado, sistemas, recuentos, motivos de rechazo, duración y listado; acceso directo a «Acceso a todos los archivos» |
| `activity_main.xml` | Botones, `ProgressBar`, franja de filtros y acción contextual bajo el mensaje vacío; `saveEnabled="false"` en la búsqueda (elimina la Hipótesis A como causa invisible) |
| `build.gradle.kts` | `versionCode 3`, `versionName 0.2.1-library-fix` |
| Cuatro cadenas `core_pick_*` | Faltaban y **rompían la compilación** del árbol de trabajo (`CoreChooser.kt`). Añadidas en español |

## 6. Cómo distingue el nuevo registro cada hipótesis

| Línea `BYNEX_SCAN` | Lectura |
|---|---|
| `stage=STORAGE isExternalStorageManager=false` | Falta la concesión formal |
| `stage=SCAN_END status=ROOT_UNREADABLE` | La app no puede listar la raíz aunque el permiso figure concedido |
| `stage=SCAN_END status=ROOT_MISSING` | La ruta configurada no es la real |
| `stage=SYSTEMS found=… accepted=0` | Las carpetas existen pero la extensión/el tipo no se acepta |
| `stage=REJECTED reason=extension_no_admitida` | El archivo existe pero BYNEX lo rechaza por extensión |
| `stage=REJECTED reason=ruta_no_resoluble` | `stat`/`canonical` falla → acceso parcial, típico de bloqueo efectivo |
| `stage=INACCESSIBLE dirs=…/nes` | La carpeta `nes` no se pudo listar |
| `stage=FILTER before=1 after=0 search="…"` | Filtro oculto (Hipótesis A) confirmado |
| `stage=FILTER before=N after=0 system=NES` con `SYSTEMS found=` sin `nes` | Hipótesis B confirmada |

## 7. Storage Access Framework: evaluación

No se adopta SAF en este sprint:

- RetroArch recibe `ROM` como **ruta absoluta**; un `content://` no lo satisface
  y rompería el contrato documentado en `docs/RETROARCH_INTEGRATION.md`.
- SAF daría acceso solo a la carpeta elegida, pero obligaría a un árbol
  paralelo de URIs persistidas para biblioteca, carátulas, historial y
  favoritos, y a mantener dos rutas distintas para el mismo juego.
- La app es el **HOME** del teléfono y necesita leer la biblioteca completa sin
  intervención del usuario en cada arranque.

Queda como alternativa si en el futuro se renuncia al lanzamiento directo en
RetroArch.

## 8. Confianza y límites

| Afirmación | Nivel |
|---|---|
| Con `NES` + `favorites_only=false` + `depth=0`, el escáner y los filtros persistidos muestran Spacegulls | **Verificado** (prueba JVM) |
| El mensaje «no coincide con la búsqueda o los filtros» exige `scan.roms` no vacío | **Verificado** (código de 0.2.0) |
| Existe un camino real por el que un filtro no persistido oculta ROMs | **Verificado** (código + comportamiento documentado de Android) |
| La causa concreta en `selene` es A o B | **Pendiente**: requiere `scripts/diagnose-library.ps1` con el teléfono conectado |
| Spacegulls aparece y arranca en el Redmi 10 | **Pendiente** de verificación física: no había dispositivo ADB conectado |

No se modificó MIUI, el bootloader, SELinux, RetroArch ni las ROMs, y no se
instaló nada en el teléfono en esta sesión.
