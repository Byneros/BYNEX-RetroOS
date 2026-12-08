# BYNEX Retro OS — Estado real del proyecto por Sprint

**Corte:** 2026-12-08 · **Rama:** `master` · **Último commit:** `3e9cda2` (2026-12-08, *Integrar el proveedor de GitHub como primer catálogo en línea (GC-5)*)
**Base del análisis:** código en `launcher/`, 13 commits registrados, árbol de trabajo limpio, documentos de `docs/`, `reports/`, `research/` y artefactos de `diagnostics/`.
**Regla:** un ítem solo se marca cumplido si existe un artefacto, registro o captura en el repositorio. Lo que depende del teléfono físico y no tiene evidencia se marca **NO VERIFICABLE**, no «hecho».

---

## 0. Cuadro de mando

| Sprint | Objetivo | Avance | Restante | Barra | Estado |
|---|---|---|---|---|---|
| **Sprint 0** | Auditoría de viabilidad y esqueleto del launcher | **100 %** | 0 % | `████████████████████` | Cerrado en entregables (firma no verificable) |
| **Sprint 1** | Medición real + lanzamiento funcional en RetroArch | **56 %** | 44 % | `███████████░░░░░░░░░` | Abierto; NES jugable, faltan controles, matriz y benchmark |
| **Sprint 1.1** | Corrección de la biblioteca (sub-sprint de 1) | **80 %** | 20 % | `████████████████░░░░` | Abierto, aceptación de UI parcial |
| **Sprint 2** | Decisión go/no-go para desbloquear | **10 %** | 90 % | `██░░░░░░░░░░░░░░░░░░` | Abierto, sin medición |
| **Sprint 3** | Build Android personalizada (si go) | **0 %** | 100 % | `░░░░░░░░░░░░░░░░░░░░` | Bloqueado por Sprint 2 |
| **Sprint 4** | Exploración mainline (opcional) | **0 %** | 100 % | `░░░░░░░░░░░░░░░░░░░░` | No iniciado |
| **Proyecto (plan por fases)** | — | **≈ 40 %** | ≈ 60 % | `████████░░░░░░░░░░░░` | 1 de 5 sprints cerrado |

**Cómo se calculan los porcentajes (auditable):** cada sprint se descompone en sus criterios de salida tal como están escritos en `docs/PROJECT_MASTER.md` §7, `reports/FEASIBILITY_REPORT.md` §6 y `docs/SYSTEM_TEST_MATRIX.md`. A cada criterio se le asigna un peso según cuánto bloquea el objetivo del sprint, y se le da un avance solo por evidencia existente. Las tablas de cada sección muestran la aritmética, de modo que cualquiera pueda recalcularla o discutir el peso — no la evidencia.
El avance global usa pesos de fase declarados (S0 20 %, S1 40 %, S2 25 %, S3 10 %, S4 5 %); es un indicador de gestión, no una medida de calidad.

### Actualización 2026-12-07 — bloqueo de Spacegulls resuelto

Con el Redmi 10 conectado por ADB se reprodujo el fallo y se encontró una
**segunda causa raíz**: RetroArch 1.22.2 no solicita permisos de almacenamiento,
así que solo abre contenido por SAF. Una ruta `/storage/emulated/0/…` en `ROM`
produce pantalla negra; la misma ROM como `saf://…` se ejecuta.

Corrección en `0.2.4-saf` (versionCode 6): `RetroArchSaf` descubre las carpetas
concedidas en las listas de RetroArch y envía la ruta SAF; `EmulatorLauncher`
prefiere SAF y avisa si no hay concesión.

Verificado en el dispositivo: suite JVM **66/66**, instrumentadas del arreglo
**2/2**, juego en pantalla (`diagnostics/screens/15-bynex-saf-launch.png`) y
audio activo de RetroArch (`dumpsys audio`, `state:started`).

**Recálculo del Sprint 1:** contrato 90 % (13,5) + lanzamiento jugable 70 %
(17,5) en lugar de 12,8 + 5,0 → **56 %**. No se sube más porque controles,
regreso con Atrás de esta sesión, matriz de sistemas y benchmark siguen sin
evidencia.

**Límite nuevo:** la concesión SAF es por carpeta. `nes` ya está concedida; el
resto de sistemas necesita abrir su carpeta una vez en RetroArch.

**Estado del versionado (actualizado 2026-12-05):** el trabajo del Sprint 1 ya está **versionado** en `4e0dc17` — 66 archivos, incluidas las correcciones 0.2.1/0.2.2/0.2.3, los cuatro tests instrumentados, los tres informes de diagnóstico, las cinco capturas, el workflow de CI y el bit de ejecución de `launcher/gradlew` (necesario para que el job de Ubuntu arranque el wrapper). El árbol de trabajo queda limpio; G-1 se cierra.

---

## 1. Qué verifiqué en esta sesión y qué no

### Verificado por inspección directa (2026-12-05)

| Comprobación | Resultado |
|---|---|
| `git log` | 1 solo commit (`cdb9019`, Sprint 0). `git status`: 14 modificados, 28+ sin seguimiento |
| Suite JVM ejecutada | **55 pruebas, 0 fallos, 0 errores** (`./gradlew testDebugUnitTest --rerun-tasks`, confirmado de nuevo el 2026-12-05 sobre `4e0dc17`; 8 clases) |
| Suite instrumentada por conteo estático | 4 clases, **9 métodos** (`CoreWarningInstrumentedTest` 2, `FileProviderTest` 3, `LibraryScanInstrumentedTest` 2, `RetroArchLaunchIntegrationTest` 2) |
| APK compilado | `launcher/app/build/outputs/apk/debug/app-debug.apk` = 2 172 364 bytes, 2026-11-25 15:57 |
| Identidad de versión en código | `versionCode = 5`, `versionName = "0.2.3-core-check"` |
| Código de las correcciones | `EmulatorLauncher.unverifiedCore()`, `Settings.KEY_CORE_ACK_PREFIX = "core_ack_unverified_"`, botón `core_check_button` → `showCoreCheck()` en `SettingsActivity` (715 líneas), cadenas `core_unverified_*` y `core_check_button` |
| Registro real de biblioteca | `diagnostics/library-report.md`: `versionCode=3`, `MANAGE_EXTERNAL_STORAGE: allow`, `SCAN_END status=READY`, `accepted=3`, `REJECTED reason=extension_no_admitida count=6` |
| Informe de RetroArch | `diagnostics/retroarch-report.md`: `intent_delivered ok`, `retroarch_in_foreground ok`, **`core_loaded fail`**, `fceumm_installed info (no verificable)` |
| Capturas | `01` muestra «1 de 3 juegos visibles · 0 favoritos · 0 duplicados», franja «Filtros activos: sistema NES» y Spacegulls-1.1; `03` muestra pantalla negra con spinner (13 KB, sin contenido) |
| Ausencia de resultados | No existe ningún `bench-*.json` ni `bench-summary.md` (solo la plantilla); no existe `system-matrix-report.md/.json`; `firmware/` está **vacío**; no hay `LICENSE` |
| Informes de fase 2 | `FEASIBILITY_REPORT.md` y `RISK_ASSESSMENT.md` siguen fechados «Sprint 0 · 2026-11-24» y conservan sus secciones de pendientes |

### No verificable en esta sesión

| Ítem | Motivo |
|---|---|
| Cualquier comportamiento en el Redmi 10 | Sin acceso ADB/físico al dispositivo (`diagnostics/inst-core-check.log`: `no devices/emulators found`) |
| DIálogo «Núcleo sin verificar» en pantalla, botón «Comprobar núcleo NES» en pantalla | Nunca se verificaron visualmente; el teléfono se desconectó de ADB el 2026-11-25 |
| Instalación efectiva de `0.2.2`/`0.2.3` | `adb install` devolvió `Success`, pero la versión instalada no se reconfirmó tras la desconexión |
| «Informe firmado» del Sprint 0 | No existe documento de aceptación/firma en el repositorio |
| Unidad de repuesto y aceptación de garantía (criterio 6/7 de Fase 2) | Depende del usuario; no hay constancia |

---

## 2. Sprint 0 — Auditoría de viabilidad

`████████████████████` **100 %** · restante 0 %

**Objetivo:** determinar si `selene` puede convertirse en consola retro y con qué ruta.

| Entregable | Evidencia | Estado |
|---|---|---|
| Investigación de 7 plataformas | `research/` (7 archivos: Batocera, Lakka, EmuELEC, RetroPie, postmarketOS, LineageOS, AOSP) | Cumplido |
| Identidad y hardware con confianza declarada | `docs/HARDWARE_SPECIFICATIONS.md`, `docs/PROJECT_MASTER.md` §2 (28 fuentes F1–F28) | Cumplido |
| Matriz de compatibilidad y riesgos | `reports/COMPATIBILITY_MATRIX.md`, `reports/RISK_ASSESSMENT.md` (R01–R20) | Cumplido |
| Recomendación ponderada | `reports/FEASIBILITY_REPORT.md`: A1 = 4,55 vs A2 = 3,30 vs demás ≤ 2,60 | Cumplido |
| Runbook de recuperación | `docs/RECOVERY_PLAN.md` | Cumplido (documentado, no ejecutado — así se declara) |
| Protocolo de benchmark | `docs/BENCHMARK_PROTOCOL.md` + `diagnostics/benchmark-template.json` | Cumplido |
| Scripts de diagnóstico de solo lectura | `scripts/diagnose-device.ps1` (32 KB), `install-launcher.ps1`, `aggregate-benchmarks.ps1` | Cumplido |
| Esqueleto del launcher | `launcher/` compilable, HOME + escaneo + Intent + FileProvider | Cumplido |
| Criterio de salida «informe firmado» | No hay firma/acta en el repositorio | **NO VERIFICABLE** |

**Pendiente real:** solo la formalidad de aceptación. Tarea P2: añadir `docs/ACTA_SPRINT0.md` con la decisión y fecha, o retirar «firmado» del criterio de salida. No bloquea nada.

---

## 3. Sprint 1 — Medición real y lanzamiento funcional

`███████████░░░░░░░░░` **56 %** · restante 44 %

| Criterio de salida | Peso | Avance | Aporte | Evidencia / falta |
|---|---|---|---|---|
| Identidad y hardware confirmados por script | 10 % | 100 % | 10,0 | `diagnostics/device-report.md` (21061119AL, selene, MT6769H, 3,62 GB, Android 13, bootloader bloqueado, slot `_a`) |
| Biblioteca y filtro NES verificados en el dispositivo | 15 % | 90 % | 13,5 | `SCAN_END READY accepted=3` + captura `01`; faltan «Todos», búsqueda, «Restablecer filtros» y diagnóstico en pantalla |
| Contrato RetroArch + aviso/comprobación de núcleo | 15 % | 90 % | 13,5 | Causa raíz de la pantalla negra resuelta con SAF y probada en el dispositivo (2/2 instrumentadas); falta ver el diálogo de núcleo en pantalla |
| **Lanzamiento jugable de Spacegulls** | 25 % | 70 % | 17,5 | Imagen y audio verificados el 2026-12-07 (`diagnostics/saf-launch-evidence-2026-12-07.md`); controles **NO** verificables (MIUI bloquea `input`); regreso ya verificado antes |
| Matriz NES/SNES/GB/GBA/MD/PS1 + casos negativos | 15 % | 10 % | 1,5 | Matriz definida; 1 intento NES fallido; sin `system-matrix-report` |
| Benchmark FPS/frametime/térmica/autonomía | 20 % | 0 % | 0,0 | Solo el protocolo y la plantilla; **cero corridas** |
| **Total** | 100 % | — | **56,0 ≈ 56 %** | |

**Lo cumplido, con evidencia:** identidad/hardware; biblioteca operativa; contrato de Intent correcto (activity exportada, rutas absolutas, extras entregados, RetroArch en primer plano); retorno a BYNEX; 55 pruebas JVM ejecutadas (55/55, 2026-12-05); APK 0.2.3 compilado e instalado.

**Estado del criterio central (actualizado 2026-12-07):** la pantalla negra se reprodujo y se explicó. No era el núcleo ni el driver de vídeo: RetroArch 1.22.2 no tiene permisos de almacenamiento y solo abre contenido por SAF. Con `ROM=saf://…` el juego se ejecuta y se ve en pantalla; con la ruta absoluta, no. Ver `diagnostics/saf-launch-evidence-2026-12-07.md`. Queda pendiente la confirmación táctil de controles y el resto de sistemas.

### Tareas pendientes del Sprint 1

| ID | Tarea | Prioridad | Depende de | Actividades específicas | Criterio de aceptación |
|---|---|---|---|---|---|
| **S1-1** | Habilitar la aceptación de UI en MIUI | P0 | Acceso físico al teléfono | Activar «Depurar USB (Ajustes de seguridad)» e «Instalar vía USB»; `adb shell svc power stayon usb`; verificar con `input tap` sin `SecurityException` | `adb shell input tap` no lanza `INJECT_EVENTS`; `adb install` del APK de test no da `USER_RESTRICTED` |
| **S1-2** | Determinar si FCEUmm está realmente instalado | P0 | S1-1 (o acceso manual al teléfono) | Abrir RetroArch → Actualizador en línea → Descargar núcleos; capturar la pantalla del actualizador y del listado de núcleos; comprobar «Cargar contenido» con la ROM desde el propio RetroArch | Captura con FCEUmm instalado **y** un núcleo visible en la lista de RetroArch; o el juego cargado desde el menú de RetroArch |
| **S1-3** | Aislar la causa de la pantalla negra | P0 | S1-2 | 3 ramas: (a) otro núcleo NES (Mesen/Nestopia) por `LIBRETRO`; (b) otro driver de vídeo en RetroArch (gl→vulkan/glcore); (c) `log_to_file` activado y registro leído con el visor de RetroArch. Registrar cada variante con captura | Se ve el primer fotograma del juego y suena audio con al menos una combinación, y queda documentado cuál |
| **S1-4** | Corregir el contrato `LIBRETRO` si S1-3 lo señala | P0 | S1-3 | Comparar el extra con lo que espera RetroArch 1.22.2 (ruta vs nombre, `libretro_directory` del cfg); ajustar `RetroArchContract`/`EmulatorLauncher`; añadir prueba JVM de la variante hallada | Prueba JVM nueva en verde + lanzamiento real con imagen y sonido |
| **S1-5** | Ejecutar la matriz de 6 sistemas y los casos negativos | P1 | S1-3 | `scripts/test-matrix.ps1 -Execute`; captura por sistema; provocar núcleo ausente, nombre inválido, override por juego | `diagnostics/system-matrix-report.md/.json` con 6 filas y 4 casos negativos, cada fila con evidencia o «no jugable» |
| **S1-6** | Ejecutar el benchmark R1 | P1 | S1-3 | 30 min por sistema (5 de calentamiento), 6 muestras del overlay, `dumpsys battery` por muestra, `bench-<fecha>-<sistema>-r1.json`, luego `aggregate-benchmarks.ps1` | `bench-summary.md` con FPS medio, p50/p95/p99, frames perdidos, temperatura y % batería/hora por sistema |
| **S1-7** | Ejecutar las pruebas instrumentadas | P1 | S1-1 | `adb install -r app-debug-androidTest.apk`; `am instrument` para las 4 clases (9 métodos) | 9/9 en verde con salida real de `am instrument` adjunta |
| **S1-8** | Verificar en pantalla el aviso y el botón de núcleo | P2 | S1-1 | Abrir juego con núcleo `UNVERIFIED`; capturar diálogo; probar «Abrir igualmente» y su no repetición; abrir Ajustes → «Comprobar núcleo NES» | Capturas del diálogo y del estado del botón; `core_ack_unverified_fceumm…` presente en preferencias |
| **S1-9** | Cerrar el sprint documentalmente | P1 | S1-10, S1-11, S1-3…S1-7 | Actualizar `PROJECT_MASTER` §7, `README` §5 y `SYSTEM_TEST_MATRIX` §2 con resultados reales | Cada criterio del Sprint 1 marcado OK/NO con su evidencia, o reconversión explícita del alcance |
| **S1-10** | Verificar controles táctiles en pantalla | P0 | S1-1 (o pulsación manual) | Abrir Spacegulls desde BYNEX y pulsar Start, dirección y botones; capturar cada estado | Imagen que avance de título a juego y respuesta visible a una pulsación |
| **S1-11** | Conceder SAF a las carpetas restantes | P1 | Acceso manual a RetroArch | Abrir una ROM de cada sistema desde RetroArch → Cargar contenido (una vez por carpeta); repetir el lanzamiento desde BYNEX | Las 6 filas de la matriz lanzan sin aviso de SAF y sin pantalla negra |

**Recomendación:** el camino a S1-9 ya no pasa por diagnosticar el negro, sino por S1-10 (confirmar controles con una pulsación humana o `Depurar USB (Ajustes de seguridad)`), S1-11 (conceder SAF a las carpetas restantes), S1-5 (matriz) y S1-6 (benchmark). S1-2/S1-3/S1-4 quedan cerrados con la evidencia del 2026-12-07.

---

## 4. Sprint 1.1 — Corrección de la biblioteca (sub-sprint)

`████████████████░░░░` **79,5 ≈ 80 %** · restante 20 %
No se suma al Sprint 1 para no contar dos veces; se informa aparte por ser un incremento con criterios propios.

| Criterio | Peso | Avance | Aporte | Evidencia / falta |
|---|---|---|---|---|
| Escaneo recupera la ROM, con estados de fallo distintos | 15 % | 100 % | 15,0 | `RomScanner.kt` (`ScanStatus`, `RejectReason`) + 17 pruebas `LibraryScanTest` + `SCAN_END READY accepted=3` real |
| Indicador de escaneo, totales visibles/detectados, franja de filtros | 15 % | 100 % | 15,0 | Captura `01`: «1 de 3 juegos visibles», «Filtros activos: sistema NES» |
| «Actualizar biblioteca» | 10 % | 100 % | 10,0 | `SCAN_START`/`SCAN_END` nuevos por apertura (PID 15211 y 17701) |
| Pulsaciones restantes («Todos», búsqueda, «Restablecer filtros», diagnóstico en pantalla) | 15 % | 30 % | 4,5 | Cubierto en JVM; en dispositivo **nunca** pulsado (MIUI bloquea input) |
| `scripts/diagnose-library.ps1` con evidencia real | 10 % | 100 % | 10,0 | Informe con dispositivo, conclusión automática correcta y defecto de `-t` corregido |
| 55 pruebas JVM | 15 % | 100 % | 15,0 | Ejecutadas 2026-12-05: 55/55, 0 fallos |
| Pruebas instrumentadas de biblioteca | 10 % | 0 % | 0,0 | `LibraryScanInstrumentedTest` compila, **nunca ejecutada** |
| APK 0.2.1 instalado y prefs conservadas | 10 % | 100 % | 10,0 | `versionCode=3` confirmado con `dumpsys`; `rom_root`, `scan_depth`, `core_NES`, filtros presentes |
| **Total** | 100 % | — | **79,5 ≈ 80 %** | |

**Tareas pendientes**

| ID | Tarea | Prioridad | Depende de | Actividades | Criterio de aceptación |
|---|---|---|---|---|---|
| **S1.1-1** | Cerrar la aceptación táctil de la biblioteca | P0 | S1-1 | Seguir `docs/MIUI_ACCEPTANCE_GUIDE.md` §3 pasos 2–6; capturas `10`–`12` | «Todos» = 3 de 3; «zelda» = mensaje de resultados ocultos; «Restablecer» vuelve a 3; Ajustes muestra `READY · aceptados 3` |
| **S1.1-2** | Ejecutar `LibraryScanInstrumentedTest` | P1 | S1-1 | Instalar APK de test; `am instrument -e class …LibraryScanInstrumentedTest` | 2/2 en verde contra la lista real de ROMs |
| ~~S1.1-3~~ | ~~Corregir la codificación de `diagnose-library.ps1`~~ | — | — | **Cerrado 2026-12-05:** el script ya escribe ASCII en la cabecera; se corrigió el `â€”` del artefacto `library-report.md`, que era mojibake de un informe anterior | Verificado: cabecera `# Informe de diagnostico de biblioteca - BYNEX Retro`, 0 ocurrencias de `â` |
| **S1.1-4** | Registrar la aceptación formal del incremento | P2 | S1.1-1, S1.1-2 | Añadir sección final a `sprint1-library-fix-evidence.md` | Documento con los 4 pendientes cerrados o marcados como no aplicables con motivo |

---

## 5. Sprint 2 — Decisión go/no-go para desbloquear

`██░░░░░░░░░░░░░░░░░░` **10 %** · restante 90 %

**Objetivo:** decidir con datos si vale la pena desbloquear el bootloader e instalar LineageOS comunitario. Los siete criterios obligatorios están en `FEASIBILITY_REPORT.md` §6.

| # | Criterio de la puerta | Estado | Evidencia |
|---|---|---|---|
| 1 | 60 FPS estables 30 min en NES/SNES/GBA/PS1, p95 < 20 ms | **0 %** | No existe ningún `bench-*.json` |
| 2 | 7 días de uso sin cuelgues ni reinicios, temperatura estable | **0 %** | No hay registro de estabilidad |
| 3 | Identidad confirmada por script | **100 %** | `device-report.md` |
| 4 | Build candidata con URL, SHA-256, maintainer, fecha | **0 %** | `research/LINEAGEOS.md` documenta árboles, no una build con hash |
| 5 | Recuperación probada (firmware fastboot + BROM/SP Flash + backup `persist`/`nvram`/boot) | **≈ 25 %** | `RECOVERY_PLAN.md` escrito y **no ejecutado**; `firmware/` vacío; sin backups |
| 6 | Unidad de repuesto o presupuesto aceptado | **NO VERIFICABLE** | Depende del usuario |
| 7 | Aceptación explícita de garantía/DRM/roturas | **NO VERIFICABLE** | Sin constancia |

**Tareas pendientes**

| ID | Tarea | Prioridad | Depende de | Actividades | Criterio de aceptación |
|---|---|---|---|---|---|
| **S2-1** | Convertir el benchmark en análisis | P0 | S1-6 | Poblar `bench-summary.md`; clasificar cada sistema Apto / Apto con ajustes / No apto; anexarlo a `FEASIBILITY_REPORT.md` §6 | Tabla de 9 sistemas con corrida que respalda cada veredicto; ningún «apto» sin overlay |
| **S2-2** | Medir estabilidad de 7 días | P0 | S1-3 | Uso diario normal; registrar cuelgues/ANR/reinicios y temperatura; `logcat` de incidentes | 7 días consecutivos sin cuelgue ni reinicio, con bitácora fechada |
| **S2-3** | Asegurar la recuperación antes de cualquier unlock | P0 | Usuario | Descargar el fastboot oficial de `selene` y su hash a `firmware/`; ejecutar y **restaurar** un backup de prueba; documentar BROM/SP Flash | `firmware/` con paquete + SHA-256; restauración probada al menos una vez y registrada |
| **S2-4** | Elegir build candidata verificable | P1 | S2-3 | Fijar URL, SHA-256, maintainer, fecha y funciones reportadas de una build `selene` | Ficha de build en `research/LINEAGEOS.md` con los cinco campos y la fecha de verificación |
| **S2-5** | Actualizar la evaluación de riesgos con datos medidos | P1 | S2-1, S2-2 | Recalcular R01/R03/R11/R20 con las mediciones; añadir riesgos nuevos observados | `RISK_ASSESSMENT.md` con fecha de Sprint 2 y riesgos puntuados sobre evidencia |
| **S2-6** | Documento de decisión go/no-go | P0 | S2-1…S2-5 | Redactar la decisión con criterios, datos y firma del usuario; actualizar `FEASIBILITY_REPORT.md` y `PROJECT_MASTER.md` §7 | Decisión escrita, con cada uno de los 7 criterios marcado y fecha; si es no-go, Fase 1 se declara producto final |

**Recomendación:** el Sprint 2 no puede arrancar en serio hasta que exista una ROM jugable. Su primera tarea real (S2-1) consume los datos del Sprint 1; por eso el orden correcto es cerrar S1-3 y S1-6 antes de abrir S2.

---

## 6. Sprint 3 — Build Android personalizada (si go)

`░░░░░░░░░░░░░░░░░░░░` **0 %** · restante 100 %
Bloqueado por la compuerta del Sprint 2. No hay ninguna actividad ejecutada: ni build descargada, ni backup, ni desbloqueo (correcto: el proyecto prohíbe escrituras hasta el go).

**Tareas pendientes (todas P0 cuando se autorice)**

| ID | Tarea | Depende de | Criterio de aceptación |
|---|---|---|---|
| S3-1 | Verificar la build candidata (hash, maintainer, funciones) y su recovery | S2-4 | SHA-256 coincide; recovery arranca |
| S3-2 | Backup completo (datos, `persist`, `nvram`, boot original) y restauración de prueba | S2-3 | Backup restaurado con éxito al menos una vez |
| S3-3 | Desbloqueo oficial del bootloader | S2-6 (go) | `ro.boot.flash.locked=0`, datos de usuario advertidos y aceptados |
| S3-4 | Instalar LineageOS + recuperar arranque si falla | S3-1…S3-3 | Sistema arranca y pasa 24 h de uso sin cuelgues |
| S3-5 | Launcher como HOME + modo kiosco (`LOCK_TASK`/device owner) | S3-4 | Arranque directo a BYNEX; salida solo por PIN/adb |
| S3-6 | Perfil de arranque y almacenamiento (microSD) | S3-5 | ROMs en microSD y biblioteca completa tras reinicio |
| S3-7 | Reversión reproducible documentada | S3-4 | Volver a MIUI siguiendo el runbook, probado una vez |

**Nota de alcance:** la licencia quedó decidida el 2026-12-08: **Apache-2.0**, con el texto completo en `LICENSE` (G-2 cerrado). RetroArch, GPLv3, se instala aparte y no se empaqueta en la build.

---

## 7. Sprint 4 — Exploración mainline (opcional)

`░░░░░░░░░░░░░░░░░░░░` **0 %** · restante 100 %
Solo existe la investigación previa (`research/POSTMARKETOS.md`): `mt6768-mainline` está activo pero no publica port para `selene`, y audio/WiFi/BT/suspensión siguen rotos en mainline. No hay evaluación formal ni criterio de salida ejecutado. Recomendación: mantenerlo congelado; no consume valor mientras la Fase 1 no esté cerrada.

---

## 8. Pendientes transversales (no pertenecen a un sprint, bloquean la credibilidad del avance)

| ID | Ítem | Prioridad | Por qué |
|---|---|---|---|
| ~~G-1~~ | ~~Versionar el trabajo del Sprint 1~~ | — | **Cerrado 2026-12-05:** commit `4e0dc17` con 66 archivos y árbol limpio |
| ~~G-2~~ | ~~Decidir e incluir `LICENSE`~~ | — | **Cerrado 2026-12-08:** licencia **Apache-2.0** decidida; `LICENSE` con el texto oficial en la raíz y README actualizado. RetroArch (GPLv3) queda fuera de la build |
| ~~G-3~~ | ~~Añadir CI mínimo (`testDebugUnitTest`)~~ | — | **Cerrado 2026-12-05:** `.github/workflows/android-unit-tests.yml` (push/PR/manual, JDK 17, reporte como artefacto) y `gradlew` en modo `100755`. Pendiente de ver solo la primera ejecución real en GitHub Actions |
| ~~G-4~~ | ~~Unificar el relato de versiones/sprints~~ | — | **Cerrado 2026-12-08:** tabla única de versiones 0.2.1→0.3.0 en `launcher/README.md` y `docs/PROJECT_MASTER.md` §7.1, y relato de sprints en §7.2 con el mismo recuento (173 pruebas JVM, 25 instrumentadas) |

---

## 8.1 BYNEX Game Center — sprints propuestos (no iniciados)

La ampliación del prompt maestro (§28–46) pide un centro de juegos con
búsqueda, proveedores, descargas, validación, instalación y ejecución. **GC-0 y
GC-1 están implementados** (catálogo unificado, proveedores locales y
validación de archivos; ver evidencia abajo). No se ha integrado ningún
proveedor en línea: no hay permisos, licencias ni APIs verificadas en el
repositorio, y el prompt prohíbe inventarlos. Se propone el siguiente orden, sin alterar los sprints
0–4:

| Sprint | Alcance | Depende de | Criterio de salida |
|---|---|---|---|
| **GC-0** | Contrato `GameProvider` + catálogo unificado + búsqueda/filtros/paginación local, con pruebas JVM | — | **Cumplido 2026-12-07:** proveedor local y proveedor de catálogo JSON con licencia declarada; búsqueda, filtros, paginación y deduplicación cubiertas por pruebas JVM |
| **GC-1** | Validación y clasificación: extensión + firma de archivo, CUE/BIN y multidisco, rechazo de ejecutables, ZIP seguro (Zip Slip, bombas) | GC-0 | **Cumplido 2026-12-07:** `MediaValidator` y `ZipSafety` con pruebas JVM de ejecutables, CUE/BIN, M3U multidisco, Zip Slip y bombas |
| **GC-2** | Cola de descargas, pausa/reanudación, estado persistente, estructura `Downloads/` | GC-1 | **Cumplido 2026-12-07:** descarga autorizada con pausa, reanudación por `Range` y SHA-256 verificado, probada en el Redmi 10 |
| **GC-3** | Instalación automática en biblioteca + carátulas locales + metadatos | GC-2 | **Cumplido 2026-12-08 por pruebas JVM:** la descarga completada se valida y se copia a `<raíz>/<sistema>/`, con carátula local y metadatos; la pantalla de descargas queda sin verificar en el dispositivo |
| **GC-4** | Base de datos local (SQLite/Room) con migraciones e índices | GC-3 | **Cumplido 2026-12-08 con SQLite del framework:** `bynex.db` con `settings`, `installed_games`, `downloads` y `library`; importación única desde las cuatro preferencias de 0.2.x. Prueba instrumentada de migración compilada, sin ejecutar por falta de dispositivo |
| **GC-5** | Proveedores en línea, uno a uno, con condiciones de uso y API verificadas | GC-0, GC-4 | **Cumplido 2026-12-08:** proveedor de GitHub Releases con ficha (URL oficial, licencia, 60 peticiones/hora); verificado contra `api.github.com` con 3 repositorios reales: licencia SPDX, filtrado por extensión/HTTPS, descarga solo con digest SHA-256 y fallos por repositorio sin ocultar los demás |
| **GC-6** | Interfaz Game Center + integración con RetroArch/BIOS | GC-3, GC-5 | **Parcial 2026-12-08:** catálogo, búsqueda, filtros, paginación y ficha probados en JVM sobre proveedores locales (`0.3.0-game-center`), y el catálogo en línea ya tiene proveedor de GitHub (GC-5, `0.4.0-github-provider`). Falta la consulta real y el recorrido en el Redmi 10 |

**Evidencia de GC-0 (2026-12-07):** `GameProvider.kt` (contrato, `LocalRomProvider`,
registro agregado con errores por proveedor), `GameCatalog.kt` (normalización,
fusión por id/hash/sistema+nombre, filtros, orden y paginación) y `CatalogJson.kt`
(lector JSON mínimo y `BynexCatalogProvider`: descarta registros sin id, nombre,
sistema o licencia; un juego comercial nunca queda como descargable y solo se
acepta descarga por HTTPS). Cobertura: `GameCatalogTest` 12 y `GameProviderTest` 14.
Suite JVM completa ejecutada el 2026-12-07: **92/92 en verde, 0 fallos** (11 clases).
Dos defectos encontrados y corregidos al ejecutarla: `errors += e.message` con
mensaje nulo no compilaba, y la deduplicación no reconocía `Spacegulls-1.1` como
`Spacegulls` (ahora `LocalRomProvider` separa la versión a `GameEntry.version`).
La pantalla de biblioteca filtra ahora con `LibraryCatalog` (adaptador
Rom↔GameEntry): búsqueda sin acentos, sistema, favoritos y orden probados, sin
deduplicar archivos distintos. La interfaz completa del Game Center sigue
perteneciendo a GC-6.

**Evidencia de GC-1 (2026-12-07):** `MediaValidation.kt` valida extensión contra
`RetroSystem`, firma real (NES, ZIP, GZIP, ELF, PE, Mach-O, DEX y clase Java),
rechaza ejecutables aunque la extensión sea de ROM y clasifica ROM, imagen de
disco, playlist o ZIP. `CueSheet` exige FILE y TRACK, comprueba que cada pista
exista y no escape de su carpeta; `M3uPlaylist` hace lo mismo por disco y valida
el CUE de cada entrada. `ZipSafety` rechaza Zip Slip (rutas absolutas o con
`..`), bombas (límite de bytes, ratio y tamaño desconocido), exceso de entradas
y ZIP vacíos, y su extracción vuelve a comprobar rutas con tope de bytes.
Cobertura: `MediaValidationTest` 10 y `ZipSafetyTest` 8; suite JVM **115/115 en
verde**. Sin conectar todavía al escaneo ni a la instalación: eso es GC-3.

**Evidencia de GC-2 (2026-12-07):** `Downloads.kt` define `DownloadRequest`
(solo autoriza licencia libre + HTTPS + SHA-256 válido), `DownloadQueue` con
transiciones explícitas, `DownloadCodec` persistente y `DownloadLayout`
(`BYNEX/Downloads/<proveedor>/<sistema>/<archivo>`, con el proveedor aceptado
solo como `slug` y cualquier otra cosa en `otros`). `DownloadEngine.kt` aporta
`HttpTransport`: descarga con `Range: bytes=N-` sobre un `.part`, tolera un
servidor que ignore el rango (200 → reinicia), reintenta una vez si el `.part`
no encaja (416), mueve el archivo al destino solo si el SHA-256 coincide y borra
el parcial en cualquier fallo o cancelación.

No se usó `DownloadManager`: sus métodos `pauseDownload`/`resumeDownload` son
`@SystemApi` y no existen en el SDK público; la pausa real se implementó sobre
el `.part` y `Range`. `AndroidDownloads` es la capa Android (cola en
`SharedPreferences`, destino en `Download/` público, progreso persistido en cada
bloque). El permiso `INTERNET` se declara en el manifest y el cleartext a
`127.0.0.1` solo se permite en builds de depuración (config de red aparte, para
las pruebas).

Verificación: suite JVM **139/139 en verde** (17 clases), incluidos
`DownloadEngineTest` 8 (descarga completa con hash, pausa + reanudación con
`Range`, hash incorrecto, servidor que ignora el rango, `.part` mayor que el
recurso, cancelación, 404/URL inválida, `Content-Range`) y `DownloadQueueTest` 9.
En el dispositivo, `DownloadsInstrumentedTest` **2/2 en verde**
(`am instrument`): tras la pausa queda el `.part` y nada instalado; la
reanudación pide `bytes=<recibido>-`; el archivo final queda en
`/storage/emulated/0/Download/BYNEX/Downloads/bynex-catalog/nes/spacegulls.nes`
(300 000 bytes, sin `.part`) y la cola persiste `COMPLETED 300000/300000` en
`bynex_downloads`. APK **0.2.5-downloads**, `versionCode` 7.

Evidencia completa en `diagnostics/gc2-downloads-evidence-2026-12-07.md`.

Dos defectos corregidos al ejecutar las pruebas heredadas: `DownloadQueueTest`
comparaba `Int` con `Long` en dos aserciones y esperaba el sistema equivocado en
la ruta, y `CoreWarningInstrumentedTest` no borraba la marca del *otro* núcleo,
por lo que heredaba una preferencia de una sesión anterior y fallaba sin que
hubiera defecto en el producto.

**Evidencia de GC-3 (2026-12-08):** `LibraryInstall.kt` conecta la descarga con
la biblioteca. Solo instala si el archivo sigue teniendo el SHA-256 declarado,
aplica `MediaValidator` (un ejecutable o un CUE con pistas ausentes no entra),
copia a `<raíz>/<sistema>/` mediante un temporal y renombrado, e instala las
pistas de CUE/BIN en la misma carpeta. Nunca sobrescribe contenido distinto:
si el destino existe con otro hash devuelve `DESTINATION_CONFLICT`; si es
idéntico, `ALREADY_INSTALLED`. La carátula local (`<juego>.png` junto al archivo
o en `covers/`) se copia a `<sistema>/covers/`, sin scraping. Los metadatos
(título, licencia, proveedor, URL de origen, hash y fecha) se guardan en
`bynex_installed` (`InstalledGames.kt`) y la pantalla de detalles los muestra.

La pantalla nueva es `DownloadsActivity`: lista la cola persistente con
progreso, permite pausar, reanudar, cancelar y quitar entradas terminadas, da de
alta una descarga manual (URL HTTPS + SHA-256 + licencia confirmada) y al
completarse instala automáticamente en la biblioteca. Al instalar se incrementa
`library_revision`, que entra en la firma de escaneo, así la pantalla principal
relee el disco al volver sin pedir «Actualizar».

Verificación: suite JVM **151/151 en verde** (18 clases), con
`LibraryInstallTest` 11 (instalación y hash verificado, carátula junto al
archivo, ejecutable rechazado, conflicto de destino, ya instalado, CUE/BIN,
destino esperado y codec de metadatos) y una prueba nueva de `DownloadQueue`
para quitar solo entradas terminadas. APK **0.2.6-gc3-install**, `versionCode` 8.

También se añadió `LibraryInstallInstrumentedTest` (6 métodos) para ejecutar la
instalación sobre el almacenamiento real de la app: ROM y carátula instaladas con
su hash, origen borrado al mover, origen conservado sin mover, hash alterado sin
tocar la biblioteca, CUE con su pista, conflicto con contenido distinto y
rechazo de un ELF con extensión `.nes`. La clase **compila**
(`compileDebugAndroidTestKotlin`) pero **no se ha ejecutado**: requiere el Redmi
10 conectado, y en esta sesión no hay dispositivo.

La pantalla no se ha recorrido en el Redmi 10: no hay servidor HTTPS real ni
acceso al dispositivo en esta sesión, y el alta manual exige que el usuario
conozca el hash del archivo.

**Evidencia de GC-4 (2026-12-08):** `BynexDatabase.kt` sustituye los cuatro
archivos de preferencias por una única base SQLite del framework (sin Room ni
dependencias nuevas, acorde con la regla del proyecto). Esquema 1:

| Tabla | Contenido | Índices |
|---|---|---|
| `settings` | clave, valor y tipo (`STRING`/`INT`/`LONG`/`BOOLEAN`/`FLOAT`) | clave primaria |
| `installed_games` | una fila por juego con título, sistema, licencia, proveedor, URL, hash y fecha | `system_folder`, `installed_at` |
| `downloads` | una fila por entrada de la cola con el `payload` del codec GC-2 | `updated_at` |
| `library` | favoritos e historial (formatos de `LibraryCodec`) | clave primaria |

`Settings`, `InstalledGamesStore`, `DownloadStore` y `LibraryStore` mantienen la
misma API pública, así que la UI no cambia; por dentro leen y escriben en la
base. La cola se guarda en una transacción (`DELETE` de lo que ya no existe +
`INSERT OR REPLACE` por entrada), de modo que una interrupción no deja media
cola. `DownloadCodec` conserva su formato de 14 campos, ahora dentro de
`downloads.payload`.

**Migración:** al abrir la base la primera vez, `onOpen` importa ajustes
(incluidos overrides de núcleo y marcas de aviso), metadatos de juegos
instalados, cola de descargas, favoritos e historial con `INSERT OR IGNORE`, y
escribe la marca `db.migrated_prefs`. Si la base ya tiene datos, esos ganan:
una migración repetida nunca pisa lo que el usuario cambió después. Los archivos
de preferencias **no se borran** a propósito: son la copia de seguridad (y la
vuelta atrás a una 0.2.x). La conversión pura vive en `PreferenceImport` y
`SettingsCodec`, así se prueba en la JVM.

Verificación: suite JVM **157/157 en verde** (19 clases), con
`PreferenceImportTest` 6 (tipos conservados, filas ordenadas, booleanos en
texto, importación de los cuatro archivos, instalación vacía y cola corrupta
ignorada). `DatabaseMigrationInstrumentedTest` (5 métodos: ajustes migrados y
sus tipos, juegos instalados, cola y favoritos, migración no repetida tras
reiniciar, base nueva vacía) **compila** con
`compileDebugAndroidTestKotlin` pero **no se ha ejecutado**: hace falta el Redmi
10. APK **0.2.7-gc4-database**, `versionCode` 9, versionado en `db29abd`.

**Evidencia de GC-6 (2026-12-08) — interfaz sobre proveedores locales:**
`GameCenter.kt` concentra toda la decisión en lógica pura: `actionFor`/
`blockerFor` eligen entre jugar (archivo local o juego instalado), descargar
(solo licencia libre + HTTPS) y abrir tienda (comercial con `officialUrl`
HTTPS), o explican por qué no hay acción (`NO_LOCAL_FILE`,
`NO_AUTHORIZED_DOWNLOAD`, `NO_OFFICIAL_STORE`, `NO_SOURCE`). `page` aplica
`GameCatalog` en memoria (búsqueda, sistema, licencia, etiquetas), pagina con
el tamaño que pida la pantalla y devuelve los errores de cada proveedor como
avisos, sin ocultar los resultados de los demás.

`GameCenterActivity` es una pantalla delgada: buscador, filtro por sistema,
orden (relevancia/nombre/año/tamaño/popularidad), paginación, avisos de
proveedor y ficha con los campos declarados y el botón de la acción disponible.
«Descargar» abre `DownloadsActivity` con el formulario rellenado (título, URL,
SHA-256 y sistema) y el usuario confirma la licencia; «Jugar» construye la
`Rom` y usa el mismo contrato de `EmulatorLauncher` que la pantalla principal;
«Abrir tienda» lanza `ACTION_VIEW`. Se entra desde el botón «Catálogo» de la
pantalla principal.

Proveedores: `LocalRomProvider` sobre la raíz configurada y, si existe,
`assets/catalog.json` con `BynexCatalogProvider`. Desde GC-5 se suma el
proveedor de GitHub cuando el operador incluye `assets/providers.json`. No se
incluye catálogo en el APK ni se inventan URLs: sin esos archivos solo aparece
la biblioteca local.

Verificación: suite JVM **173/173 en verde** (20 clases) con `GameCenterTest`
16 (acciones y bloqueos, paginación, búsqueda en memoria, filtro por sistema,
favoritos por id y por ruta, avisos por proveedor, campos del detalle y
tamaño). `assembleDebug` produce **0.3.0-game-center** (`versionCode` 10) y
`compileDebugAndroidTestKotlin` sigue en verde. **La pantalla no se ha
recorrido en el Redmi 10:** el 2026-12-08 el teléfono apareció conectado por ADB
(`21061119AL`, Android 13), pero MIUI rechazó la instalación
(`INSTALL_FAILED_USER_RESTRICTED`) e impidió inyectar toques (`INJECT_EVENTS`).
El intento completo está en `diagnostics/device-session-2026-12-08.md`.

**Evidencia de GC-5 (2026-12-08) — proveedor de GitHub Releases:**
`GitHubProvider.kt` implementa el primer proveedor en línea, limitado a los
repositorios que el operador declare en `assets/providers.json`
(`{"github": ["propietario/repo", {"repo": "propietario/otro", "system": "nes"}]}`). No busca
repositorios por su cuenta ni sigue enlaces de terceros. Por cada repositorio
hace dos peticiones (ficha y versiones) con `HttpURLConnection` solo HTTPS,
tiempo de espera acotado y tope de 512 KB por respuesta.

Reglas aplicadas antes de publicar un juego: la licencia SPDX del repositorio
debe autorizar distribuir (dominio público, MIT, Apache-2.0, GPL/LGPL/AGPL, MPL,
BSD, CC-BY…); el asset debe tener extensión de ROM reconocida, y si esa
extensión pertenece a varios sistemas (`chd`, `iso`, `bin`) se exige `system`
en la declaración; la URL debe ser HTTPS; el nombre del asset se usa como título
sin inventar metadatos. La descarga solo se ofrece si el asset trae digest
SHA-256 publicado: sin hash, el juego queda como referencia con `officialUrl`.
Un repositorio con licencia no autorizada, caído o con respuesta inválida se
informa como fallo de esa fuente y no oculta los juegos de los demás. El
presupuesto de peticiones (60 por hora, ventana deslizante) corta la consulta
antes de recibir un 403.

Verificación: suite JVM **197/197 en verde** (21 clases), con
`GitHubProviderTest` 23 (parseo de repositorios y de `providers.json`, ficha y
versiones, preferencia por la estable, licencias, assets con y sin digest,
extensiones ambiguas, fallo de red/404/licencia en un repositorio sin ocultar
otro, presupuesto agotado y su reinicio, rechazo de HTTP y ficha del
proveedor). APK **0.4.0-github-provider**, `versionCode` 11.

Dos defectos corregidos al ejecutar la suite el 2026-12-08: `GitHubProviderTest`
fallaba en «el resumen del validador muestra los errores» porque el validador
abandonaba la entrada al encontrar un sistema desconocido y nunca llegaba a
notar que el mismo repositorio aparecía repetido; ahora registra el repositorio
para contrastar duplicados (sigue sin publicarlo si su sistema no es válido) y
el resumen informa los dos errores. También se actualizaron los recuentos de
pruebas que el documento arrastraba de la versión anterior.

**Verificación en vivo (misma fecha):** `GitHubLiveTest` consultó
`api.github.com` con `HttpCatalogTransport` real sobre tres repositorios
públicos —`ChaoticSPARTAN1/LightGunFrameworkCollection_Public` (MIT, ROM +
instaladores `.exe`), `afska/piugba` (MIT, ROMs `.gba` + ZIP) y
`pinobatch/240p-test-mini` (GPL-2.0, release sin digest)—. Publicó 8 juegos: las
5 ROMs con digest quedaron descargables; las 3 del release de 2023 quedaron como
referencia; ningún `.exe`, `.zip` ni `.7z` entró al catálogo. El SHA-256 de
`zapper_demo.nes` publicado por la API coincide con el archivo descargado
(65 552 bytes, ROM iNES). Evidencia y salida literal en
`diagnostics/github-live-evidence-2026-12-08.md` y
`diagnostics/github-live-2026-12-08.log`. La prueba es opt-in
(`BYNEX_LIVE_GITHUB=1`) y queda excluida de la suite normal y de CI para no
depender de la red.

También se añadió `assets/providers.example.json` con la plantilla comentada
(JSON sin comentarios: claves `_comentario` que el parser ignora y dos
repositorios reales) y el botón **Ajustes → «Proveedores del catálogo»**, que
valida el `providers.json` incluido en el APK y muestra repositorios, sistema y
errores de sintaxis, sistema desconocido o duplicados. El APK sigue sin incluir
`providers.json` a propósito: sin ese archivo el proveedor no se crea y no hay
ninguna petición de red.

**Lo que queda de GC-6:** la lectura en línea y el filtrado por licencia, HTTPS
y digest ya están verificados en JVM contra la API real. Falta el recorrido de la
pantalla en el Redmi 10: el 2026-12-08 el teléfono estuvo conectado dos veces y
MIUI rechazó la instalación en ambas. En la segunda pasada se aisló el
mecanismo: el interruptor **Instalar vía USB** ya está activo para BYNEX, pero
MIUI abre su diálogo `AdbInstallActivity` y lo cierra 202 ms después sin
intervención (`INSTALL_CANCELED_BY_USER`, `installerPkg=null`). No hay atajo por
ADB (`convert_perm_GetInstall` no es escribible desde shell) y la inyección de
toques sigue denegada. Evidencia literal en
`diagnostics/miui-install-blocker-2026-12-08.log`, capturas `18` y `19`, y
procedimiento corregido en `docs/MIUI_ACCEPTANCE_GUIDE.md` §1.1. La migración de
preferencias a SQLite está escrita y probada en JVM, pero su recorrido real
(instalar 0.2.6, abrir 0.2.7 y ver los datos) exige el teléfono.

## 9. Próximos pasos, en orden

1. ~~**G-1** — commit del Sprint 1 y sus evidencias.~~ Hecho en `4e0dc17`.
2. ~~**G-2** — decidir la licencia y añadir `LICENSE`;~~ Hecho el 2026-12-08: **Apache-2.0**.
3. **S1-1 / S1.1-1** — sesión con el teléfono desbloqueado: activar «Depurar USB (Ajustes de seguridad)», **reiniciar** el teléfono y aceptar el diálogo de MIUI en los ~200 ms que dura (o instalar el APK desde el propio teléfono). Cierra de golpe la aceptación de UI de la biblioteca y habilita las pruebas instrumentadas. Ver `docs/MIUI_ACCEPTANCE_GUIDE.md` §1.1.
4. ~~**S1-2 / S1-3** — resolver la pantalla negra con evidencia del propio RetroArch.~~ **Cerrado 2026-12-07:** la causa era SAF, no el núcleo; ver `diagnostics/saf-launch-evidence-2026-12-07.md`.
5. **S1-5 / S1-6** — matriz de sistemas y benchmark R1 en cuanto haya un juego en pantalla.
6. **S2-1 / S2-3** — análisis del benchmark y recuperación probada; después, decisión go/no-go.
7. ~~**GC-3** — conectar la descarga (GC-2) con `MediaValidator` y la instalación en biblioteca.~~ Hecho el 2026-12-08 por pruebas JVM; falta verlo en pantalla.
8. ~~**GC-4** — base de datos local con migración.~~ Hecho el 2026-12-08 (`bynex.db`, importación única desde las preferencias 0.2.x); falta ver la migración en el teléfono.
9. ~~**GC-6 (interfaz local)** — pantalla de catálogo, búsqueda, filtros, paginación y ficha sobre los proveedores locales.~~ Hecho el 2026-12-08 (`0.3.0-game-center`, `GameCenterTest` 17); falta recorrerla en el teléfono.
10. ~~**GC-5** — proveedor en línea con licencia y API verificadas.~~ Hecho el 2026-12-08 (`0.4.0-github-provider`, `GitHubProviderTest` 23 y `GitHubLiveTest` contra `api.github.com`); falta el recorrido del Game Center en el teléfono, bloqueado por MIUI.

**Lectura honesta del estado:** la ingeniería del launcher va por delante del objetivo del sprint. Hay correcciones reales, verificadas en el dispositivo y con pruebas; lo que falta es la validación de producto (un juego funcionando y números de rendimiento). Con el criterio actual, **el Sprint 1 no puede declararse completado**, y el proyecto no está en condiciones de abrir el Sprint 2.
