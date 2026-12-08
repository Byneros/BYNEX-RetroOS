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

## Búsqueda verificada en pantalla (15:16)

`adb shell input` sigue bloqueado por MIUI (`INJECT_EVENTS`), así que la
comprobación se hizo con una prueba instrumentada que escribe en el campo real y
captura la pantalla desde la app:

- `LibrarySearchInstrumentedTest` → **OK (1 test)**.
- Escribir `zzz-sin-resultados` deja la lista en 0 (aserción).
- Escribir `space` deja **1** resultado y el título empieza por `Spacegulls`.
- Captura: `diagnostics/screens/16-bynex-busqueda-catalogo.png`, donde se ven el
  campo con `space`, la franja «Filtros activos: sistema NES · búsqueda «space»»
  y la fila Spacegulls.

La actividad se arrancó con `am start` desde el propio test porque un inicio
por instrumentación se considera segundo plano y el sistema lo bloquea.
