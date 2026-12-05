# Informe de diagnostico de biblioteca - BYNEX Retro

**Generado:** 2026-11-25 14:45:48-05:00  
**Script:** diagnose-library.ps1 v1.0.0 (solo lectura)  
**Paquete:** org.bynex.retro  
**Raiz configurada:** /storage/emulated/0/BYNEX/ROMs  

> Informe generado sin modificar el dispositivo: sin root, sin cambios de permisos y sin tocar ROMs ni preferencias.

## 1. Dispositivo y version

| Campo | Valor |
|---|---|
| Dispositivo autorizado | True |
| Version instalada | versionName=0.2.1-library-fix |
| versionCode | versionCode=3 minSdk=26 targetSdk=34 |

## 2. Permiso de almacenamiento

| Comprobacion | Salida |
|---|---|
| Declarado en manifest | True |
| appops get MANAGE_EXTERNAL_STORAGE | Uid mode: MANAGE_EXTERNAL_STORAGE: allow MANAGE_EXTERNAL_STORAGE: default; time=+38m18s233ms ago |

## 3. Carpeta de ROMs

| Comprobacion | Salida |
|---|---|
| adb shell ve la raiz | True |
| Ruta canonica | /storage/emulated/0/BYNEX/ROMs |
| Entradas en la raiz | dreamcast, gb, gba, gbc, megadrive, n64, nes, psp, psx, snes |
| stat de la ROM | 65552 /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes |

## 4. Archivos por carpeta de sistema

| Carpeta | Existe | Entradas | Aceptadas | Rechazadas |
|---|---|---|---|---|
| nes | True | 1 | 1 |  |
| snes | True | 0 | 0 |  |
| gb | True | 0 | 0 |  |
| gba | True | 1 | 0 | Donkey Kong Country (USA) (Rev 1).sfc |
| megadrive | True | 9 | 2 | _leggime.txt, _leiame.txt, _liesmich.txt, _lisezmoi.txt, _readme.txt, images, media |
| psx | True | 0 | 0 |  |
| n64 | True | 0 | 0 |  |
| nds | False | 0 | 0 |  |
| psp | True | 0 | 0 |  |
| dreamcast | True | 0 | 0 |  |

## 5. Preferencias guardadas

| Clave | Valor |
|---|---|
| rom_root | /storage/emulated/0/BYNEX/ROMs |
| scan_depth |  |
| system_filter | NES |
| favorites_only |  |
| sort_order | NAME |

## 6. Registro BYNEX_SCAN (lo que ve el proceso de la app)

```text
11-25 14:45:51.755 17701 17701 I BYNEX_SCAN: stage=SCAN_START depth=0 root=/storage/emulated/0/BYNEX/ROMs
11-25 14:45:51.757 17701 17701 I BYNEX_SCAN: stage=STORAGE isExternalStorageManager=true
11-25 14:45:51.811 17701 17723 I BYNEX_SCAN: stage=SCAN_END status=READY exists=true isDirectory=true readable=true root=/storage/emulated/0/BYNEX/ROMs canonical=/storage/emulated/0/BYNEX/ROMs
11-25 14:45:51.812 17701 17723 I BYNEX_SCAN: stage=SYSTEMS found=NES,SNES,GB,GBA,MEGADRIVE,PSX,N64,PSP,DREAMCAST filesSeen=9 accepted=3 inaccessible=0 truncated=false
11-25 14:45:51.814 17701 17723 I BYNEX_SCAN: stage=REJECTED reason=extension_no_admitida count=6 files=Donkey Kong Country (USA) (Rev 1).sfc,_leggime.txt,_leiame.txt,_liesmich.txt,_lisezmoi.txt,_readme.txt
11-25 14:45:51.814 17701 17723 I BYNEX_SCAN: stage=DURATION ms=50
11-25 14:45:51.909 17701 17701 I BYNEX_SCAN: stage=FILTER before=3 after=1 system=NES favoritesOnly=false search=none
11-25 14:45:51.917 17701 17701 I BYNEX_SCAN: stage=FILTER before=3 after=1 system=NES favoritesOnly=false search=none
11-25 14:45:51.920 17701 17701 I BYNEX_SCAN: stage=FILTER before=3 after=1 system=NES favoritesOnly=false search=none
```

## 7. Conclusion automatica

- Se rechazaron archivos por extension: comprueba que la ROM tenga una extension admitida y este en la carpeta de su sistema (p. ej. .sfc en snes/).
- El proceso de BYNEX ve y acepta las ROMs: status=READY, accepted=3.

## 8. Limitaciones

- adb shell se ejecuta como usuario shell: que vea la carpeta NO demuestra que el proceso de BYNEX la vea.
- El script no concede permisos ni modifica nada; si falta acceso, se indica como accion manual.
- Un Intent o un escaneo correcto no demuestran que el juego arranque: eso requiere mirar la pantalla del telefono.

---

Siguiente paso manual (si hay permiso insuficiente): Ajustes de Android -> Aplicaciones ->
BYNEX Retro -> Permisos -> Acceso a todos los archivos. El script no lo hace por ti.

