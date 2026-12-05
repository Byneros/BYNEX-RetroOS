# Informe de diagnóstico — dispositivo BYNEX Retro OS

**Generado:** 2026-11-24T14:48:43-05:00  
**Script:** diagnose-device.ps1 v1.0.0 (solo lectura)  
**Serie:** `12f395970505`  
**Duración:** 1.3 s

> Este informe se generó sin modificar el dispositivo. Todos los datos provienen de consultas ADB/fastboot de solo lectura.

## 1. Identidad

| Campo | Valor |
|---|---|
| `ro.product.brand` | Redmi |
| `ro.product.manufacturer` | Xiaomi |
| `ro.product.model` | 21061119AL |
| `ro.product.name` | selene_global |
| `ro.product.device` | selene |
| `ro.product.vendor.device` | selene |
| `ro.product.board` | selene |
| `ro.board.platform` | mt6768 |
| `ro.hardware` | mt6768 |
| `ro.boot.hardware` | mt6768 |
| `ro.product.cpu.abi` | arm64-v8a |
| `ro.product.cpu.abilist` | arm64-v8a,armeabi-v7a,armeabi |

**Comprobación de codename:** OK (`selene`).

## 2. Sistema

| Propiedad | Valor |
|---|---|
| `ro.build.version.release` | 13 |
| `ro.build.version.sdk` | 33 |
| `ro.build.version.security_patch` | 2024-01-01 |
| `ro.build.version.incremental` | V14.0.4.0.TKULMCR |
| `ro.build.display.id` | TP1A.220624.014 |
| `ro.build.type` | user |
| `ro.build.tags` | release-keys |
| `ro.miui.ui.version.name` | V140 |
| `ro.miui.ui.version.code` | 14 |
| `ro.miui.region` | CO |
| `ro.miui.cust_variant` | co |
| `ro.secure` | 1 |
| `ro.debuggable` | 0 |
| `ro.boot.flash.locked` | 1 |
| `ro.boot.verifiedbootstate` | green |
| `ro.boot.veritymode` | enforcing |
| `ro.boot.slot_suffix` | _a |
| `ro.boot.hwc` | Global |
| `ro.boot.hwlevel` | MP |

## 3. Bootloader y seguridad

| Indicador | Valor |
|---|---|
| Bootloader bloqueado (`flash.locked`) | 1 |
| Verified boot | green |
| dm-verity | enforcing |
| Slot activo | _a |
| SELinux | Enforcing |
| `ro.debuggable` | 0 |

## 4. Hardware

| Campo | Valor |
|---|---|
| SoC (`/proc/cpuinfo`) | MT6769H |
| Núcleos | 8 |
| RAM total | 3.62 GB (3798000 kB) |
| ABI | arm64-v8a |
| Pantalla | Physical size: 1080x2400 |
| Densidad | Physical density: 440 Override density: 421 |

## 5. Almacenamiento

| Punto de montaje | Tamaño | Usado | Libre | Uso |
|---|---|---|---|---|
| `/data/user/0` | 105G | 53G | 51G | 51% |
| `/storage/emulated` | 105G | 53G | 51G | 51% |
| `/storage` | 1.8G | 0 | 1.8G | 0% |

## 6. Batería

- Nivel: **91%**
- Salud: buena (2)
- Estado: cargando (2)
- Temperatura: 34.5 °C
- Voltaje: 4324 mV

## 7. Dispositivos de entrada

_No se detectaron dispositivos de entrada._

## 8. Apps de emulación instaladas

Paquetes totales: 372.

_No se detectaron emuladores instalados._

## 9. Fastboot

_No disponible:_ dispositivo no está en fastboot.

## 10. Avisos

_Sin avisos._

## 11. Incógnitas del Sprint 1

| Incógnita | Estado |
|---|---|
| Modelo y codename reales | Confirmado |
| RAM y almacenamiento | Confirmado / Confirmado |
| Versión MIUI/Android | Confirmado |
| Estado del bootloader | Confirmado |
| Slot activo | Confirmado |
| Panel/táctil | Pendiente |
| Batería y temperatura | Confirmado |
| Apps de emulación | Confirmado |

## 12. Datos brutos (recortados)

```text
MemTotal:        3798000 kB
MemFree:           63688 kB
MemAvailable:    1359312 kB
Buffers:            2172 kB
Cached:          1370060 kB
SwapCached:       406300 kB
Active:          1855276 kB
Inactive:         911596 kB
Active(anon):    1032492 kB
Inactive(anon):   380324 kB
Active(file):     822784 kB
Inactive(file):   531272 kB
[... truncado a 12 líneas ...]
```

Ver `device-report.json` para los datos completos.
