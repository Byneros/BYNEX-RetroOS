# GC-2 — Gestor de descargas, evidencia real (2026-12-07)

Dispositivo: `12f395970505` (21061119AL, selene, Android 13).
APK: **0.2.5-downloads**, `versionCode 7`, 2 267 085 bytes.

## Qué se implementó

| Pieza | Archivo | Contenido |
|---|---|---|
| Dominio | `launcher/app/src/main/java/org/bynex/retro/Downloads.kt` | `DownloadRequest` (solo libre + HTTPS + SHA-256), `DownloadQueue` con transiciones explícitas, `DownloadCodec`, `DownloadLayout`, `Sha256` |
| Transporte | `.../DownloadEngine.kt` | `HttpTransport` con `Range: bytes=N-`, `.part`, reinicio si el servidor ignora el rango, un reintento ante 416, hash verificado antes de mover |
| Android | `.../AndroidDownloads.kt` | Cola en `SharedPreferences`, destino `Download/BYNEX/Downloads/…`, progreso persistido por bloque |
| Manifest | `.../AndroidManifest.xml` | `INTERNET` |
| Pruebas | `DownloadEngineTest`, `DownloadQueueTest`, `DownloadsInstrumentedTest` | Ver abajo |

## Por qué no se usa `DownloadManager`

`DownloadManager.pauseDownload(long...)` y `resumeDownload(long...)` son
`@SystemApi`: no existen en el SDK público (`compileSdk 34`) y el compilador los
rechaza. La pausa real se resolvió sobre el `.part` + `Range`, que además no
vuelve a bajar lo ya recibido.

## Suite JVM

```
cd launcher && ./gradlew testDebugUnitTest
BUILD SUCCESSFUL
139 pruebas, 17 clases, 0 fallos
```

`DownloadEngineTest` (8): descarga completa con hash; pausa → `.part` y
reanudación con `bytes=<recibido>-`; hash distinto borra el parcial; servidor
que ignora el rango reinicia; `.part` mayor que el recurso → 416 y reintento;
cancelación sin restos; 404 y URL inválida; `Content-Range`.
`DownloadQueueTest` (9): autorización, transiciones, persistencia, codec
tolerante, estructura de carpetas, vector SHA-256 conocido.

## Prueba en el dispositivo

```
adb shell am instrument -w -r \
  -e class org.bynex.retro.DownloadsInstrumentedTest \
  org.bynex.retro.test/androidx.test.runner.AndroidJUnitRunner
OK (2 tests)
```

`descargaPausaReanudaYVerificaHash`:

- tras la pausa: estado `PAUSED`, `.part` presente, destino ausente
  (nada se instala sin hash verificado);
- al reanudar: el servidor recibe `bytes=<recibido>-`;
- al terminar: `COMPLETED`, `.part` borrado, archivo final de 300 000 bytes
  cuyo SHA-256 coincide con el declarado.

`unHashDistintoNoInstala`: estado `FAILED`, error «SHA-256 no coincide», sin
archivo final ni parcial.

Artefactos en el teléfono:

```
/storage/emulated/0/Download/BYNEX/Downloads/bynex-catalog/nes/spacegulls.nes
  -rw-rw---- 300000 bytes
(sin archivos .part)
```

```
run-as org.bynex.retro cat shared_prefs/bynex_downloads.xml
<string name="queue">gull-instrumentado|…|COMPLETED|300000|300000||…</string>
```

El APK de depuración permite cleartext **solo a 127.0.0.1** mediante
`app/src/debug/res/xml/network_security_config.xml`; el APK de release no lo
incluye y sigue exigiendo HTTPS.

## Límites de esta verificación

- No hay flujo de usuario todavía: sin pantalla de descargas y sin proveedor en
  línea, la descarga se ejerce desde pruebas. El flujo real pertenece a GC-3
  (instalación en biblioteca) y GC-6 (interfaz del Game Center), y exige decidir
  qué proveedor autoriza descargas y con qué licencia.
- `CoreWarningInstrumentedTest` fallaba por falta de aislamiento (no borraba la
  marca del *otro* núcleo y heredaba una preferencia anterior); se corrigió el
  `@Before`, pero **no se pudo volver a ejecutar** en esta sesión (ver abajo).
- MIUI volvió a bloquear la instalación por ADB (`INSTALL_FAILED_USER_RESTRICTED`)
  después de que `connectedDebugAndroidTest` desinstalara la app al agotar el
  tiempo. Para instalar de nuevo hay que activar «Instalar vía USB» en Opciones
  de desarrollador con el teléfono desbloqueado; ese es el mismo bloqueo S1-1 ya
  documentado. Consecuencia: el paquete `org.bynex.retro` **no está instalado**
  en el teléfono al cerrar esta sesión.
