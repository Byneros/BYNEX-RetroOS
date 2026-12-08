# Guía: completar la aceptación de UI en MIUI 14 (Redmi 10)

Esta guía existe porque el 2026-11-25 la aceptación quedó a medias: MIUI bloquea
`adb shell input` (`SecurityException: ... INJECT_EVENTS`) y también rechazó la
instalación del APK de test (`INSTALL_FAILED_USER_RESTRICTED`). Con los ajustes
de abajo, las pulsaciones por ADB y las pruebas instrumentadas funcionan.

**No hace falta root ni desbloquear el bootloader.**

---

## 1. Requisitos en el teléfono

1. **Opciones de desarrollador** activas (Ajustes → Sobre el teléfono → tocar
   «Versión de MIUI» 7 veces).
2. **Depuración USB** activa y la huella del PC autorizada.
3. Ajustes → Ajustes adicionales → Opciones de desarrollador →
   **Depurar USB (Ajustes de seguridad)** activado. Es el interruptor que
   permite inyectar eventos y, en muchas unidades, instalar APK por USB.
   - MIUI puede pedir cuenta Mi o tarjeta SIM para activarlo.
   - Si aparece **«Instalar vía USB»**, actívalo también: es lo que permite
     instalar el APK de test.
4. Mantener la pantalla encendida durante la sesión:

```bash
adb shell svc power stayon usb
```

5. Desbloquear el teléfono y dejarlo en la pantalla de inicio de BYNEX.

### 1.1 Si «Instalar vía USB» ya está activo y la instalación sigue fallando

Comprobado en el Redmi 10 el 2026-12-08: con BYNEX activado en esa lista, MIUI
sigue cancelando la instalación. No es el interruptor; MIUI abre su diálogo
`com.miui.permcenter.install.AdbInstallActivity`, lo dibuja y lo cierra **202 ms**
después sin que nadie lo toque:

```text
E Pm: install msg : Failure [INSTALL_CANCELED_BY_USER]
E PKMSImpl: MIUILOG- assertCallerAndPackage: uid=2000, installerPkg=null, msg=Install canceled by user
```

Detalle y salida completa en `diagnostics/miui-install-blocker-2026-12-08.log`
y `diagnostics/device-session-2026-12-08.md`. En ese caso:

1. Activar también **Depurar USB (Ajustes de seguridad)** (puede pedir cuenta Mi).
2. **Reiniciar** el teléfono: MIUI aplica los interruptores de instalación al
   arrancar, no en caliente.
3. Dejar el teléfono en el inicio, con la pantalla encendida, lanzar
   `adb install -r …` y **tocar «Instalar» en el teléfono** en cuanto aparezca;
   el diálogo no espera.
4. Si sigue igual, instalar el APK **desde el propio teléfono**: `adb push` a
   `Descargas`, abrirlo con el explorador de archivos. Ese camino no pasa por
   `AdbInstallActivity` y también sirve para la aceptación de UI.

No hay atajo por ADB: `settings put secure convert_perm_GetInstall 1` (la clave
de MIUI para este permiso) falla con `SecurityException` en el shell del sistema.
Ten en cuenta además que `svc power stayon usb` no surte efecto en esta unidad:
`stay_on_while_plugged_in` sigue en 0, así que la pantalla se apaga sola y hay
que volver a desbloquearla antes de cada intento.

## 2. Comprobar que los toques ya funcionan

```bash
adb shell input keyevent KEYCODE_WAKEUP
adb shell input tap 540 1200
```

Si no aparece `SecurityException`, está listo. Si sigue apareciendo, el
interruptor del paso 3 no está realmente activo en esa unidad.

## 3. Aceptación manual de la biblioteca

Con BYNEX abierto y el filtro guardado en NES:

| Paso | Acción | Resultado esperado |
|---|---|---|
| 1 | Pantalla principal | «1 de 3 juegos visibles» y Spacegulls visible |
| 2 | Abrir el desplegable de sistema y elegir **Todos** | «3 de 3 juegos visibles» y Spacegulls sigue |
| 3 | Escribir `zelda` en **Buscar juego…** | «Ningún juego coincide con la búsqueda o los filtros.», franja con `búsqueda «zelda»` y botón **Restablecer filtros** |
| 4 | Pulsar **Restablecer filtros** | Vuelve a 3, la franja desaparece y la búsqueda queda vacía |
| 5 | Pulsar **Actualizar** | El recuento se mantiene; `adb logcat -s BYNEX_SCAN:V` muestra un `SCAN_START`/`SCAN_END` nuevo |
| 6 | **Ajustes → Diagnóstico de biblioteca** | `Estado: READY`, `Archivos vistos: 3 · aceptados: 3` |
| 7 | Abrir Spacegulls | Ver §4 |

Coordenadas: usa `adb shell uiautomator dump` y localiza el `bounds` del texto
que quieras pulsar; el centro `(x1+x2)/2, (y1+y2)/2` es el punto del `input tap`.
No se fijan aquí porque cambian con la resolución y la versión de la app.

Capturas:

```bash
adb exec-out screencap -p > diagnostics/screens/10-todos.png
adb exec-out screencap -p > diagnostics/screens/11-busqueda-zelda.png
adb exec-out screencap -p > diagnostics/screens/12-restablecido.png
```

## 4. Lanzamiento de Spacegulls (bloqueado hoy por el núcleo)

Antes de probar el juego, instalar el núcleo en el propio RetroArch:

1. Abrir RetroArch → **Actualizador en línea** → **Descargar núcleos**.
2. Marcar **Nintendo - NES / Famicom (FCEUmm)** y descargar.
3. Volver a BYNEX y abrir Spacegulls.

Comportamiento esperado con `0.2.2-core-warning`:

- El primer intento muestra **«Núcleo sin verificar»** con el nombre del núcleo
  y su carpeta, y tres salidas: **Abrir igualmente**, **Abrir RetroArch** y
  **Cancelar**.
- «Abrir igualmente» recuerda la decisión para ese núcleo y no vuelve a avisar.
- Confirmar una ejecución en **Ajustes → Diagnóstico de RetroArch** también
desactiva el aviso para ese núcleo (evidencia de que funciona).
- **Ajustes → Comprobar núcleo NES (FCEUmm)** (0.2.3+) muestra el estado y los
pasos de descarga con un acceso directo a RetroArch.
- Si el núcleo está instalado, el juego debe mostrar imagen y sonido; si algo
  falla, `scripts/diagnose-retroarch.ps1 -LaunchTest` deja el informe en
  `diagnostics/retroarch-report.md`.

Capturas:

```bash
adb exec-out screencap -p > diagnostics/screens/13-aviso-nucleo.png
adb exec-out screencap -p > diagnostics/screens/14-spacegulls.png
```

## 5. Pruebas instrumentadas (opcional)

Con «Instalar vía USB» activo:

```bash
cd launcher
export ANDROID_HOME=<repo>/.tooling/android-sdk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w \
  -e class org.bynex.retro.CoreWarningInstrumentedTest \
  org.bynex.retro.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w \
  -e class org.bynex.retro.LibraryScanInstrumentedTest \
  org.bynex.retro.test/androidx.test.runner.AndroidJUnitRunner
```

`CoreWarningInstrumentedTest` verifica el preflight del núcleo sin abrir
actividades. `LibraryScanInstrumentedTest` ya cubre el filtro NES y «Todos»
contra la lista real.

## 6. Qué dejar registrado

- Capturas `10`–`14` en `diagnostics/screens/`.
- Salida de `scripts/diagnose-library.ps1 -LaunchApp` y
  `scripts/diagnose-retroarch.ps1 -LaunchTest`.
- Actualizar `diagnostics/sprint1-acceptance-2026-11-25.md` con lo que quedó
  verificado y lo que no, sin simular resultados.

## 7. Reversión

```bash
adb shell svc power stayon false   # vuelve a permitir que la pantalla se apague
```

`svc power stayon usb` solo afecta mientras el cable USB esté conectado.
