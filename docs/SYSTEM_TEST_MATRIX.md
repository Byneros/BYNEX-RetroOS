# Matriz de pruebas por sistema — Xiaomi Redmi 10 `selene`

**Estado: NO EJECUTADA.** El 2026-11-24 `adb devices` no listó ningún
dispositivo conectado, así que no hay resultados físicos que registrar. Esta
matriz define el procedimiento y las casillas a rellenar; no se inventan valores.

Automatización: `scripts/test-matrix.ps1` recorre los sistemas, lanza la primera
ROM de cada carpeta en RetroArch con el núcleo recomendado y captura el logcat.
La aceptación visual (imagen, sonido, controles, regreso) sigue siendo manual.

---

## 1. Preparación

1. Telefono conectado por USB, depuración USB autorizada y desbloqueado.
2. Batería > 40 % y modo avión opcional para descartar interrupciones.
3. APK instalado: `org.bynex.retro` 0.2.0-retroarch-contract o posterior.
4. Núcleos instalados en RetroArch → Actualizador en línea → Descargar núcleos
   (al menos los de la columna «núcleo por defecto»).
5. Una ROM de prueba por sistema en `<raíz>/<carpeta>/`.

## 2. Matriz

| # | Sistema | Carpeta | Núcleo por defecto | ROM de prueba | Arranque | Imagen | Sonido | Controles | Regreso a BYNEX | Estado |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | NES | `nes` | `fceumm_libretro_android.so` | Spacegulls-1.1.nes | ☐ | ☐ | ☐ | ☐ | ☐ | Pendiente |
| 2 | SNES | `snes` | `snes9x_libretro_android.so` | | ☐ | ☐ | ☐ | ☐ | ☐ | Pendiente |
| 3 | GB/GBC | `gb` | `gambatte_libretro_android.so` | | ☐ | ☐ | ☐ | ☐ | ☐ | Pendiente |
| 4 | GBA | `gba` | `mgba_libretro_android.so` | | ☐ | ☐ | ☐ | ☐ | ☐ | Pendiente |
| 5 | Mega Drive | `megadrive` | `genesis_plus_gx_libretro_android.so` | | ☐ | ☐ | ☐ | ☐ | ☐ | Pendiente |
| 6 | PlayStation | `psx` | `pcsx_rearmed_libretro_android.so` | | ☐ | ☐ | ☐ | ☐ | ☐ | Pendiente |

Criterios de aprobado por fila:

- **Arranque:** se ve el primer fotograma del juego (no menú de RetroArch, no
  pantalla negra).
- **Imagen:** sin tearing ni marco negro permanente.
- **Sonido:** audio audible y sin bucles.
- **Controles:** mando/teclado responde en el juego.
- **Regreso:** Atrás/Salir vuelve a BYNEX con la biblioteca intacta.

## 3. Procedimiento automatizado

```powershell
# Sin -Execute: solo lista las ROMs detectadas y el núcleo que enviaría.
powershell -ExecutionPolicy Bypass -File .\scripts\test-matrix.ps1

# Con -Execute: lanza cada sistema y guarda logcat + informe.
powershell -ExecutionPolicy Bypass -File .\scripts\test-matrix.ps1 -Execute

# Sistema concreto y carpeta de núcleos explícita
powershell -ExecutionPolicy Bypass -File .\scripts\test-matrix.ps1 -Execute `
  -Systems NES,SNES -CoresDir /data/user/0/com.retroarch/cores
```

Salida: `diagnostics/system-matrix-report.md` y `.json` con, por sistema, ROM
usada, núcleo enviado, si el Intent se entregó, actividad en primer plano y
hallazgos del logcat (`No content, starting dummy core`,
`Failed to open libretro core`, `is not a file, core name or directory`).

## 4. Casos negativos obligatorios

| Caso | Cómo provocarlo | Resultado esperado | Estado |
|---|---|---|---|
| Núcleo ausente | Asignar `mesen` a NES (o núcleo no instalado) | Diálogo «Núcleo no encontrado», sin abrir RetroArch | Pendiente |
| Nombre inválido | Ajustes → NES → `/` | Aviso «Nombre de núcleo no válido», no se guarda | Pendiente |
| Núcleo por juego | Menú largo en una ROM → núcleo alternativo | Solo ese juego cambia de núcleo; el resto del sistema no | Pendiente |
| Sin RetroArch | Desinstalar RetroArch en un perfil de prueba | Aviso + «Abrir con» | No ejecutar en el dispositivo principal |

## 5. Registro de resultados

Añadir una sección por ejecución con fecha, versión de la app, versión de
RetroArch y salida de `diagnostics/system-matrix-report.md`. No marcar una fila
como aprobada sin evidencia (captura o línea de log).
