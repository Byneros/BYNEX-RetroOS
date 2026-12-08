# GC-5 — Verificación en vivo del proveedor de GitHub

**Fecha:** 2026-12-08 (20:20–20:30 UTC) · **APK:** `0.4.0-github-provider` (`versionCode` 11)
**Alcance:** primera consulta real del proveedor a `https://api.github.com`, con
tres repositorios públicos de licencia libre. Sustituye la limitación «solo
transporte simulado» de la evidencia anterior de GC-5.

## Cómo se ejecutó

La prueba en vivo es opt-in: sin la variable se omite, para no depender de la red
ni del límite de peticiones. Con ella se ejecuta la suite normal más la prueba
real:

```bash
cd launcher
BYNEX_LIVE_GITHUB=1 ./gradlew testDebugUnitTest \
    --tests org.bynex.retro.GitHubLiveTest --rerun-tasks
```

`GitHubLiveTest` construye el mismo `GitHubCatalogProvider` que usa la app, con
`HttpCatalogTransport` real (solo HTTPS, tiempos de espera y tope de 512 KB), y
declara tres repositorios reales:

| Repositorio | Licencia SPDX | Release elegida | Uso en la prueba |
|---|---|---|---|
| `ChaoticSPARTAN1/LightGunFrameworkCollection_Public` | MIT → `OPEN_SOURCE` | `v1.0` (2026-12-05) | ROM + instaladores `.exe`: deben filtrarse los ejecutables |
| `afska/piugba` | MIT → `OPEN_SOURCE` | `v1.11.6` (2026-01-26) | ROMs `.gba` con digest junto a ZIP: solo entran las ROMs |
| `pinobatch/240p-test-mini` | GPL-2.0 → `OPEN_SOURCE` | `v0.23` (2023-03-03) | Release sin `digest`: se publica como referencia, sin descarga |

## Resultado

`BUILD SUCCESSFUL`. La prueba terminó sin fallos: `error == null`, sin `failures`
por proveedor y 8 juegos publicados. Salida literal (`diagnostics/github-live-2026-12-08.log`):

```
BYNEX_LIVE_GH game=gh:afska/piugba/v1.11.6/piugba.arcade.dev.gba name='piugba.arcade.dev' system=gba license=OPEN_SOURCE download=true sha256=2de970f9f4f4…
BYNEX_LIVE_GH game=gh:afska/piugba/v1.11.6/piugba.arcade.prod.gba name='piugba.arcade.prod' system=gba license=OPEN_SOURCE download=true sha256=ac4f38f20d60…
BYNEX_LIVE_GH game=gh:afska/piugba/v1.11.6/piugba.full.dev.gba name='piugba.full.dev' system=gba license=OPEN_SOURCE download=true sha256=dbbcfefadf1c…
BYNEX_LIVE_GH game=gh:afska/piugba/v1.11.6/piugba.full.prod.gba name='piugba.full.prod' system=gba license=OPEN_SOURCE download=true sha256=eed649a6aad5…
BYNEX_LIVE_GH game=gh:chaoticspartan1/lightgunframeworkcollection_public/v1.0/zapper_demo.nes name='zapper demo' system=nes license=OPEN_SOURCE download=true sha256=495c84ea6874…
BYNEX_LIVE_GH game=gh:pinobatch/240p-test-mini/v0.23/240pee.nes name='240pee' system=nes license=OPEN_SOURCE download=false sha256=
BYNEX_LIVE_GH game=gh:pinobatch/240p-test-mini/v0.23/240pee_mb.gba name='240pee mb' system=gba license=OPEN_SOURCE download=false sha256=
BYNEX_LIVE_GH game=gh:pinobatch/240p-test-mini/v0.23/gb240p.gb name='gb240p' system=gb license=OPEN_SOURCE download=false sha256=
BYNEX_LIVE_GH provider=Homebrew en GitHub rate=60/3600s
```

Comprobaciones que pasaron:

- **Ficha real:** `full_name`, `html_url`, `description` y `license.spdx_id` se
  leyeron de la respuesta de GitHub; MIT y GPL-2.0 se tradujeron a
  `OPEN_SOURCE`.
- **Versión elegida:** la última estable (`v1.0`, `v1.11.6`, `v0.23`), no drafts
  ni prereleases.
- **Filtrado de assets:** los `.exe`, `.zip` y `.7z` del repositorio de light
  guns no entraron al catálogo; solo `zapper_demo.nes` y las cuatro ROMs `.gba`
  de piugba.
- **Descarga autorizada:** las 5 ROMs con `digest` quedaron con
  `downloadAuthorized=true` y URL HTTPS. `240pee.nes`, `240pee_mb.gba` y
  `gb240p.gb` (release de 2023, sin digest) quedaron como referencia con
  `downloadUrl` vacía.
- **Sistema:** `nes`, `gba` y `gb` se resolvieron por extensión, sin declarar el
  sistema en la especificación.
- **Presupuesto:** se consumieron 6 de 60 peticiones (dos por repositorio); el
  resto de la cuota quedó disponible (`core remaining=25` tras todas las
  ejecuciones de la sesión).

## Comprobación del digest

Para confirmar que el SHA-256 publicado por GitHub corresponde al archivo real se
descargó una de las ROMs autorizadas:

```bash
curl -sSL -o zapper_demo.nes \
  https://github.com/ChaoticSPARTAN1/LightGunFrameworkCollection_Public/releases/download/v1.0/zapper_demo.nes
sha256sum zapper_demo.nes
# 495c84ea68748598f95f76225b80914560ce5c45de5c54bbfa2298c958bf5a53 *zapper_demo.nes (65 552 bytes)
```

El hash coincide con el `digest` que devolvió la API y con el `sha256` del
`GameEntry`, y el archivo es un ROM iNES real (`NES ROM image (iNES): 2x16k PRG,
4x8k CHR`). No se ejecutó ningún juego con estas ROMs: solo se verificó la
cadena ficha → asset → hash.

## Límites de esta evidencia

- Es una prueba JVM contra la API: **no** recorre la pantalla del Game Center ni
  pasa por el instalador de la app. La lista de 8 juegos es la que el proveedor
  entregaría a la UI.
- La prueba en vivo **no corre por defecto** ni en CI (`BYNEX_LIVE_GITHUB=1` es
  obligatorio). El APK sigue sin incluir `providers.json`: quien compile decide
  qué repositorios consulta.
- La API cambia: si un repositorio borra una release, se vuelve prerelease o
  cambia de licencia, la prueba puede fallar aunque el código sea correcto. La
  prueba así lo declara al nombrar los repositorios y la release en el código.
- Sin autenticación el límite real es 60 peticiones por hora y por IP; declarar
  más de 30 repositorios agota la ventana antes de terminar.
