# Diagnostico de integracion BYNEX -> RetroArch

Generado: 2026-11-25T15:16:34.4471847-05:00  
Modelo: 21061119AL (selene) - Android 13 SDK 33 - arm64-v8a

## Contrato usado

```
am start -n com.retroarch/com.retroarch.browser.retroactivity.RetroActivityFuture `
  -e ROM "/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes" `
  -e LIBRETRO "/data/user/0/com.retroarch/cores/fceumm_libretro_android.so"
```

## Comprobaciones

| Comprobacion | Estado | Detalle |
|---|---|---|
| retroarch_installed | ok | com.retroarch 1.22.2 |
| activity_exported | ok | priority=0 preferredOrder=0 match=0x0 specificIndex=-1 isDefault=false com.retroarch/.browser.retroactivity.RetroActivityFuture |
| core_path_absolute | ok | /data/user/0/com.retroarch/cores/fceumm_libretro_android.so |
| core_path_not_data_data | ok | correcto |
| rom_path_absolute | ok | /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes |
| rom_exists | ok | -rw-rw---- 1 root everybody 65552 2026-11-24 15:43 /storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes |
| cores_dir_readable_by_shell | info | Almacenamiento privado de RetroArch: no legible sin root (esperado) |
| cores_dir_readable_by_run_as | info | run-as no disponible (build no depurable): no se puede verificar sin root |
| fceumm_installed | info | no verificable desde ADB |
| intent_delivered | ok | Starting: Intent { cmp=com.retroarch/.browser.retroactivity.RetroActivityFuture (has extras) } Status: ok LaunchState: COLD Activity: com.retroarch/.browser.retroactivity.RetroActivityFuture TotalTime: 402 WaitTime: 406 Complete |
| retroarch_in_foreground | ok | topResumedActivity=ActivityRecord{1bedeac u0 com.retroarch/.browser.retroactivity.RetroActivityFuture} t42} |
| core_loaded | fail | Sin lineas RetroArch en el logcat: no se puede afirmar que el nucleo o el contenido cargaran. |
| retroarch_logcat | warn | sin lineas RetroArch: no se puede verificar la carga del nucleo |

## Prueba de lanzamiento

- Solicitada: True
- Intent entregado: True
- Actividad en primer plano: topResumedActivity=ActivityRecord{1bedeac u0 com.retroarch/.browser.retroactivity.RetroActivityFuture} t42}
- Hallazgo: Sin lineas RetroArch en el logcat: no se puede afirmar que el nucleo o el contenido cargaran.

## Logcat (RetroArch, ultimas lineas)

```
(sin lineas RetroArch en el logcat)
```

