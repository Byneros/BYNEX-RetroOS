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

## Lo que sí quedó verificado

- El dispositivo es el Redmi 10 esperado y ADB funciona.
- El escritorio MIUI está operativo y sin ningún icono de BYNEX
  (`diagnostics/screens/17-device-state.png`, copia ligera en
  `17-device-state-small.jpg`): la app nunca llegó a instalarse, como confirma
  `pm list packages`.
- El APK `0.4.0-github-provider` compila y la suite JVM pasa (ver
  `diagnostics/github-live-evidence-2026-12-08.md`).
- El bloqueo no es del proyecto: es la política de MIUI ya documentada.
