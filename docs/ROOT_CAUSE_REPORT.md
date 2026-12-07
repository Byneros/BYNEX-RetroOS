# Informe de causa raíz — pantalla negra al lanzar Spacegulls desde BYNEX

**Fecha:** 2026-11-24 · **Versión analizada:** BYNEX Retro 0.1.0-skeleton (código
anterior a este cambio), RetroArch 1.22.2, Android 13 / MIUI 14, `selene`.

**Clasificación:** defecto de contrato de integración en el launcher. No es un
fallo del dispositivo, de MIUI ni de RetroArch.

---

## 1. Síntoma

- BYNEX detecta `Spacegulls-1.1.nes` y abre RetroArch.
- La pantalla de RetroArch queda **negra**.
- El mismo juego, lanzado manualmente en RetroArch con FCEUmm, funciona.

## 2. Comportamiento del código anterior

`EmulatorLauncher.RetroArchAdapter.launchIntent` enviaba:

```kotlin
putExtra("ROM", rom.file.absolutePath)   // correcto: ruta absoluta
putExtra("LIBRETRO", core)               // core = "mesen_libretro_android.so"
```

`core` venía de `RetroSystem.core` / `Settings.coreFor`: un **nombre de archivo**,
sin carpeta. El log confirmaba `LIBRETRO: mesen_libretro_android.so`.

## 3. Causa raíz

**`LIBRETRO` debe ser la ruta absoluta de un archivo `.so`.** RetroArch trata el
extra como argumento `--libretro`; si el valor no es un archivo, un nombre de
núcleo resoluble ni un directorio, lo descarta:

```
W/RetroArch: --libretro argument "mesen_libretro_android.so" is not a file,
             core name or directory. Ignoring.
E/RetroArch: [Core] Frontend is built for dynamic libretro cores, but path is
             not set. Cannot continue.
E/RetroArch: Fatal error received in: "init_libretro_symbols()"
```

En Android ese error fatal deja la actividad viva con una superficie negra, sin
diálogo ni excepción en el launcher (issue upstream #19357). Coincide con todos
los síntomas.

## 4. Factores contribuyentes

| # | Factor | Efecto | Estado |
|---|---|---|---|
| 1 | `LIBRETRO` como nombre suelto | RetroArch sin núcleo → ventana negra | **Corregido** |
| 2 | NES apuntaba a Mesen, no a FCEUmm | Núcleo distinto al validado manualmente; Mesen puede no estar instalado | **Corregido** (FCEUmm por defecto) |
| 3 | Sin comprobación previa del núcleo | Un `.so` ausente produce el mismo negro sin diagnóstico | **Corregido** (aviso + no lanzar) |
| 4 | `/data/data/...` en la prueba ADB | RetroArch 1.22.2 rechaza esa forma desde noviembre de 2026 (#20131) | **Corregido** (`/data/user/0/...`) |
| 5 | Carpeta de núcleos privada de RetroArch | BYNEX no puede verificar el `.so` con permisos normales | **Mitigado** (estado `UNVERIFIED` + diagnóstico) |
| 6 | PS1 apuntaba a Beetle PSX | No es el núcleo recomendado del proyecto | **Corregido** (PCSX ReARMed) |

No se confirmó en el registro del usuario cuál de los dos primeros factores
ocurrió: la prueba manual usó FCEUmm, por lo que pudo existir además un núcleo
Mesen ausente. Ambos producen el mismo síntoma y ambos están cubiertos.

## 5. Por qué la prueba ADB no era suficiente

`am start ... -e LIBRETRO /data/user/0/com.retroarch/cores/fceumm_libretro_android.so`
usa la forma de ruta correcta, pero:

1. Solo prueba el contrato, no la ruta de código de BYNEX.
2. No se verificó en logcat que el núcleo cargara ni que el contenido arrancara.
3. Un Intent entregado no demuestra ejecución (puede seguir habiendo pantalla
   negra por un núcleo ausente o incompatible).

Por eso ahora se distinguen `INTENT_SENT`, `EMULATOR_OPENED`, `RUN_UNCONFIRMED` y
`RUN_CONFIRMED`, y el script recoge el logcat de RetroArch.

## 6. Corrección aplicada

1. Contrato centralizado en `RetroArchContract.kt`: componente, extras y rutas
   absolutas; el nombre del núcleo se normaliza y se une a la carpeta resuelta.
2. Resolución de carpeta: configuración del usuario → `libretro_directory` legible
   → `/data/user/0/<pkg>/cores`.
3. Núcleo ausente o inválido: **no se envía el Intent**; diálogo con diagnóstico
   y accesos a RetroArch/Ajustes.
4. Núcleo no verificable: se lanza, se registra `UNVERIFIED` y se avisa una vez.
5. FCEUmm por defecto para NES; PCSX ReARMed para PS1; núcleo por sistema
   editable y normalizado.
6. Registro de lanzamientos privado, sin datos personales, y pantalla de
   diagnóstico con confirmación humana de ejecución.
7. Pruebas unitarias del contrato y prueba instrumentada contra el RetroArch
   instalado.

## 7. Addendum 2026-12-07 — segunda causa raíz, medida en el dispositivo

La corrección del nombre del núcleo era necesaria pero **no suficiente**. Con
`LIBRETRO` ya en forma de ruta absoluta y FCEUmm instalado, el Intent seguía
dejando la ventana en negro.

**Causa:** RetroArch 1.22.2 no solicita permisos de almacenamiento (solo
`INTERNET`, `VIBRATE`, servicios en primer plano y su permiso propio). En
Android 11+ únicamente lee contenido por SAF, con una concesión por carpeta que
el usuario otorga en su propio selector. Una ruta `/storage/emulated/0/…` en el
extra `ROM` no es accesible para él.

**Comprobado en `selene`:**

| `ROM` enviado | Resultado |
|---|---|
| `/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes` | pantalla negra |
| `saf://content:%2F%2F…tree%2Fprimary%253ABYNEX%252FROMs%252Fnes/Spacegulls-1.1.nes` | juego en pantalla |
| raíz SAF padre `primary:BYNEX/ROMs` o `primary:` | pantalla negra (la concesión es por carpeta) |

**Corrección:** `RetroArchSaf` lee las raíces concedidas desde las listas de
reproducción de RetroArch (legibles en `Android/media/com.retroarch/RetroArch/playlists`)
y envía la ROM como `saf://`. Si no hay raíz que la cubra, BYNEX conserva la
ruta absoluta pero avisa al usuario. Evidencia completa en
`diagnostics/saf-launch-evidence-2026-12-07.md`.

**Límite honesto:** la concesión se otorga por carpeta. Cada carpeta de sistema
de `BYNEX/ROMs` debe abrirse una vez en RetroArch para que el lanzamiento
automático funcione sin aviso.

## 8. Lo que este informe NO afirma

- No se dispone del logcat del fallo original, solo del síntoma y del código.
- **No se ha validado físicamente** que Spacegulls ya se ejecute con imagen y
  sonido: eso requiere instalar el APK y confirmarlo en `selene`.
- No se modificó RetroArch, MIUI, el bootloader ni el almacenamiento del usuario.
