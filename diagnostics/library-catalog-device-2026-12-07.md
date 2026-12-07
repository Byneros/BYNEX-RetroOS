# Biblioteca con catálogo GC-0 — prueba en Redmi 10 (2026-12-07)

Dispositivo: `12f395970505` (21061119AL, selene, Android 13).
APK: `launcher/app/build/outputs/apk/debug/app-debug.apk`, 2 346 839 bytes,
instalado con `adb install -r` → **Success**; `versionCode=6`,
`versionName=0.2.4-saf`.

## Lo verificado

| Comprobación | Resultado |
|---|---|
| Instalación | Success; paquete `org.bynex.retro` actualizado |
| Arranque | `MainActivity` es la actividad resumida; proceso 29655 sin excepción |
| Escaneo con `MediaValidator` | `SCAN_END status=READY`, `SYSTEMS found=… filesSeen=9 accepted=4` |
| Rechazos | solo `reason=extension_no_admitida count=5` (readmes); ningún falso positivo |
| Filtro con `LibraryCatalog` | `FILTER before=4 after=1 system=NES favoritesOnly=false search=none` |
| Estabilidad | sin `AndroidRuntime` ni ANR en el logcat de la sesión |

El escaneo real conserva la biblioteca (4 juegos) y la validación no descarta
ninguna ROM legítima; el filtro del catálogo se ejecuta en el dispositivo.

## Lo NO verificado, y por qué

La comprobación visual de la **búsqueda** no se pudo hacer:

- El teléfono estaba dormido (`mWakefulness=Asleep`).
- `adb shell input keyevent`, `input text` y `input tap` fallan con
  `SecurityException: INJECT_EVENTS`, el bloqueo MIUI ya documentado en S1-1.
- Ni `monkey` ni `am start -f 0x00280000` (turn screen on / show when locked)
  despertaron la pantalla.
- La captura `screencap` sale negra (12 KB sin contenido) y se descartó: no es
  evidencia.

Para cerrarlo hace falta pulsar el teléfono una vez y activar «Depurar USB
(Ajustes de seguridad)» (S1-1); después basta escribir `space` en el buscador y
capturar que queda «1 de 4 juegos visibles».
