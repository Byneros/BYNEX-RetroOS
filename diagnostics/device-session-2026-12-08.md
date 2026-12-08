# Sesión con el Redmi 10 — 2026-12-08

**Objetivo:** recorrer el Game Center de `0.4.0-github-provider` (GC-5/GC-6) en
el teléfono y documentar la aceptación en pantalla.

**Resultado:** **NO VERIFICABLE.** El dispositivo está conectado y responde, pero
MIUI bloquea la instalación del APK y la inyección de toques. No se pudo abrir la
app ni tomar capturas del Game Center.

## Dispositivo

| Dato | Valor | Cómo se obtuvo |
|---|---|---|
| Modelo | `21061119AL` (Redmi 10, `selene`) | `adb shell getprop ro.product.model` |
| Android | 13 | `adb shell getprop ro.build.version.release` |
| MIUI | `V140` | `adb shell getprop ro.miui.ui.version.name` |
| Estado ADB | `12f395970505  device` | `adb devices` |
| Paquetes BYNEX instalados | ninguno; solo `com.retroarch` | `adb shell pm list packages` |

ADB usado: `.tooling/android-sdk/platform-tools/adb.exe` (no está en `PATH`).

## Qué falló

### 1. Instalación rechazada

```text
$ adb install -r launcher/app/build/outputs/apk/debug/app-debug.apk
Performing Streamed Install
adb: failed to install ...: Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]
```

También se intentó sin el flujo `adb install`, con el APK en `/data/local/tmp` y
el instalador del sistema:

```text
$ adb push app-debug.apk /data/local/tmp/bynex.apk   # correcto
$ adb shell pm install -r /data/local/tmp/bynex.apk
Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]

$ adb shell cmd package install -r /data/local/tmp/bynex.apk
Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]
```

`settings list global` no muestra una opción modificable por ADB para levantar
esta restricción; es una confirmación de MIUI en el teléfono.

### 2. Inyección de toques denegada

Para confirmar el diálogo de instalación o recorrer la app habría hecho falta
`adb shell input`:

```text
$ adb shell input keyevent KEYCODE_WAKEUP
java.lang.SecurityException: Injecting input events requires the caller ...
to have the INJECT_EVENTS permission.
```

Es el mismo bloqueo descrito en `docs/MIUI_ACCEPTANCE_GUIDE.md` y en las
sesiones anteriores: sin «Depurar USB (Ajustes de seguridad)» activo, MIUI no
acepta eventos inyectados.

## Qué falta para cerrar la aceptación

**(Actualizado al final de esta sesión: el paso 1 ya está hecho y no basta. Ver
«Segunda pasada», más abajo.)**

En el Redmi 10, con el teléfono desbloqueado:

1. **Opciones de desarrollador → Instalar vía USB** (activar).
2. **Opciones de desarrollador → Depurar USB (Ajustes de seguridad)** (activar).
3. Conectar de nuevo y aceptar la huella RSA.
4. Ejecutar:

```bash
ADB=.tooling/android-sdk/platform-tools/adb.exe
$ADB install -r launcher/app/build/outputs/apk/debug/app-debug.apk
$ADB shell am start -n org.bynex.retro/.GameCenterActivity
```

La sesión debería recorrer: catálogo con las ROMs locales, búsqueda, filtro por
sistema, paginación, ficha y avisos. Para ver el proveedor de GitHub en pantalla
hay que compilar antes con `assets/providers.json` (ver
`launcher/app/src/main/assets/providers.example.json` y el botón de validación en
Ajustes); el APK de esta sesión no lo incluye a propósito.

## Segunda pasada (16:20–16:45) — el interruptor ya está activo y aun así falla

El teléfono volvió a conectarse el mismo día. Se repitieron los intentos y se
encontró la causa exacta del rechazo, que no es el interruptor.

**Evidencia nueva:**

| Artefacto | Qué muestra |
|---|---|
| `diagnostics/screens/18-phone-state-2026-12-08.png` | MIUI → Opciones de desarrollador → **Instalar vía USB**, con **BYNEX Retro activado** y el aviso «Se negó la instalación de estas aplicaciones vía USB» |
| `diagnostics/screens/19-install-dialog-2026-12-08.png` | Captura tomada 4 s después de lanzar la instalación: **no aparece ningún diálogo** que aceptar |
| `diagnostics/miui-install-blocker-2026-12-08.log` | Salida literal de ajustes, los cuatro caminos de instalación y el `logcat` del intento |

**Mecanismo (logcat, 16:40:40):** MIUI no rechaza por política de una vez;
abre su propio diálogo de confirmación y lo cierra solo:

```text
16:40:40.429 ActivityTaskManager: START ... cmp=com.miui.securitycenter/com.miui.permcenter.install.AdbInstallActivity
16:40:40.455 ... state:RESUMED  (pid 9187)
16:40:40.572 ... state:PAUSED
16:40:40.631 E Pm: install msg : Failure [INSTALL_CANCELED_BY_USER]
16:40:40.631 E PKMSImpl: MIUILOG- assertCallerAndPackage: uid=2000, installerPkg=null, msg=Install canceled by user
16:40:40.632 E WindowManager: WindowLeaked: Activity ... AdbInstallActivity has leaked window
```

El diálogo se dibuja (974×765), pierde el foco a los 120 ms y la sesión se marca
como cancelada por el usuario. Duración total: **202 ms**.

**Lo que sí se descartó esta vez:**

| Hipótesis | Resultado |
|---|---|
| El interruptor «Instalar vía USB» está apagado | **Falso**: está activo para BYNEX (`screens/18`) |
| Falta el permiso general `convert_perm_GetInstall` | `settings get secure convert_perm_GetInstall` = **0**; `settings put` falla con `SecurityException: requires WRITE_SECURE_SETTINGS` (shell de MIUI, sin root) |
| La ruta `adb install` es el problema | Falso: `pm install` y la sesión `install-create`/`install-write`/`install-commit` fallan igual, y la sesión sí se crea |
| La pantalla está bloqueada | Falso: `isKeyguardShowing=false`, `mScreenOn=true`, `mScreenState=ON`, `mState=ON`; `wm dismiss-keyguard` no cambia nada |
| Faltan ajustes de desarrollo | Falso: `development_settings_enabled=1`, `adb_enabled=1`, `install_non_market_apps=1` |

**Lo que sigue igual:** `adb shell input` da `INJECT_EVENTS`, así que ni siquiera se
puede pulsar el botón del diálogo. Y `svc power stayon usb` deja
`stay_on_while_plugged_in=0` (MIUI no acepta la escritura desde shell), así que la
pantalla sigue apagándose sola; las capturas `20`–`22` de esta pasada salieron
negras y se descartaron.

**Acción humana que queda (no delegable a ADB):**

1. Con el teléfono **desbloqueado y la pantalla encendida**, activar
   **Depurar USB (Ajustes de seguridad)** y, si MIUI lo pide, iniciar sesión con
   cuenta Mi (es el interruptor que MIUI exige además de «Instalar vía USB»).
2. Reiniciar el teléfono: MIUI aplica ambos interruptores de instalación solo
   tras un reinicio.
3. Con el teléfono en la pantalla de inicio y la pantalla encendida, lanzar
   `adb install -r app-debug.apk` **y pulsar «Instalar»/«Permitir» en el teléfono
   en los primeros segundos**: el diálogo de MIUI dura ~200 ms si nadie lo toca.

Si tras el reinicio sigue el mismo `INSTALL_CANCELED_BY_USER`, la vía alternativa
es instalar el APK desde el propio teléfono (copiar a `Descargas` con
`adb push` y abrirlo con el explorador de archivos), que no pasa por
`AdbInstallActivity`.

## Lo que sí quedó verificado

- El dispositivo es el Redmi 10 esperado y ADB funciona.
- El escritorio MIUI está operativo y sin ningún icono de BYNEX
  (`diagnostics/screens/17-device-state.png`, copia ligera en
  `17-device-state-small.jpg`): la app nunca llegó a instalarse, como confirma
  `pm list packages`.
- El APK `0.4.0-github-provider` compila y la suite JVM pasa (ver
  `diagnostics/github-live-evidence-2026-12-08.md`).
- El bloqueo no es del proyecto: es la política de MIUI ya documentada.
