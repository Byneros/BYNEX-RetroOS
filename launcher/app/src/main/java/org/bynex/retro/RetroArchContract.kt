package org.bynex.retro

import android.content.Context
import java.io.File

/**
 * Contrato de lanzamiento de RetroArch en Android, tal como lo documenta
 * Libretro y como lo implementa RetroArch 1.22.2:
 *
 *     am start -n <pkg>/com.retroarch.browser.retroactivity.RetroActivityFuture \
 *       -e ROM "/storage/emulated/0/ROMs/nes/game.nes" \
 *       -e LIBRETRO "/data/user/0/<pkg>/cores/fceumm_libretro_android.so"
 *
 * Reglas verificadas en el código fuente oficial:
 * - El componente es siempre `com.retroarch.browser.retroactivity.RetroActivityFuture`,
 *   también en los paquetes `com.retroarch.aarch64` y `com.retroarch.ra32`.
 * - `ROM` y `LIBRETRO` son rutas absolutas de archivo. Un nombre de núcleo
 *   suelto (p. ej. `mesen_libretro_android.so`) no es un archivo ni una ruta
 *   válida: RetroArch lo descarta ("not a file, core name or directory") y
 *   arranca sin núcleo, mostrando una ventana negra (issue #19357).
 * - Desde noviembre de 2026 RetroArch solo carga núcleos de sus propias
 *   carpetas y rechaza la forma `/data/data/<pkg>/...`; `/data/user/0/<pkg>/...`
 *   sí se acepta (issue #20131). Por eso el valor predeterminado es
 *   `/data/user/0/<pkg>/cores`.
 * - `CONFIGFILE` es opcional: no se envía para respetar la configuración que el
 *   usuario ya tenga en RetroArch.
 * - El manifiesto de 1.22.2 no declara `ACTION_VIEW` para ROMs, así que
 *   "Abrir con" nunca abre RetroArch: la alternativa manual es abrir la
 *   actividad principal de RetroArch y cargar el contenido desde su menú.
 */
object RetroArchContract {
    const val ACTIVITY = "com.retroarch.browser.retroactivity.RetroActivityFuture"

    const val EXTRA_ROM = "ROM"
    const val EXTRA_CORE = "LIBRETRO"

    /** Paquetes oficiales de RetroArch para Android. */
    val PACKAGES = listOf("com.retroarch", "com.retroarch.aarch64", "com.retroarch.ra32")

    const val CORE_SUFFIX = "_libretro_android.so"

    /**
     * Normaliza lo que el usuario escribe a un nombre de núcleo Android.
     *
     * Acepta `fceumm`, `fceumm_libretro`, `fceumm_libretro.so`,
     * `fceumm_libretro_android.so` o una ruta absoluta a cualquiera de ellos y
     * devuelve siempre el nombre de archivo. Un `.so` que no sigue la
     * convención se respeta tal cual. Devuelve null si no hay nombre.
     */
    fun normalizeCoreFileName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val file = trimmed.substringAfterLast('/').substringAfterLast('\\').trim()
        if (file.isEmpty() || file == "." || file == "..") return null

        if (file.endsWith(".so")) {
            return when {
                file.endsWith(CORE_SUFFIX) -> file
                file.endsWith("_libretro.so") ->
                    file.removeSuffix(".so") + "_android.so"
                else -> file
            }
        }
        val base = file.removeSuffix("_libretro_android").removeSuffix("_libretro")
        if (base.isEmpty()) return null
        return base + CORE_SUFFIX
    }

    /** Carpeta de núcleos predeterminada de RetroArch en Android. */
    fun defaultCoreDir(packageName: String): String = "/data/user/0/$packageName/cores"

    fun corePath(coreDir: String, fileName: String): String =
        coreDir.trim().trimEnd('/') + "/" + fileName

    /**
     * Archivos `retroarch.cfg` candidatos en almacenamiento compartido, de más
     * específico a más genérico. Se leen solo si son legibles; la app nunca
     * accede a `/data/user/0/<pkg>` de RetroArch.
     */
    fun configCandidates(packageName: String): List<String> = listOf(
        "/storage/emulated/0/Android/data/$packageName/files/retroarch.cfg",
        "/sdcard/Android/data/$packageName/files/retroarch.cfg",
        "/storage/emulated/0/RetroArch/retroarch.cfg",
        "/sdcard/RetroArch/retroarch.cfg"
    )

    /**
     * Extrae `libretro_directory` de un retroarch.cfg. Devuelve null si no
     * aparece o si no es una ruta absoluta, porque una ruta relativa depende
     * del directorio de trabajo de RetroArch y no es fiable desde fuera.
     */
    fun parseLibretroDirectory(config: String): String? {
        for (line in config.lineSequence()) {
            val clean = line.trim()
            if (clean.isEmpty() || clean.startsWith("#")) continue
            val index = clean.indexOf('=')
            if (index <= 0) continue
            if (clean.substring(0, index).trim() != "libretro_directory") continue
            val value = clean.substring(index + 1).trim().trim('"').trim()
            if (value.isEmpty()) return null
            // `~` y rutas relativas no se resuelven fuera de RetroArch.
            if (!value.startsWith("/")) return null
            return value.trimEnd('/').ifEmpty { null }
        }
        return null
    }

    /**
     * Comprueba el contenido de una carpeta de núcleos.
     *
     * - `PRESENT`/`MISSING` solo cuando la carpeta es legible.
     * - `UNVERIFIED` cuando no se puede listar (caso habitual: almacenamiento
     *   privado de RetroArch en Android 11+), o cuando `strict` es false y la
     *   carpeta no existe.
     */
    fun inspectCoreDir(dir: File, fileName: String, strict: Boolean = false): CoreAvailability {
        if (!dir.isDirectory) {
            return if (strict) CoreAvailability.MISSING else CoreAvailability.UNVERIFIED
        }
        if (!dir.canRead()) return CoreAvailability.UNVERIFIED
        val entries = dir.list() ?: return CoreAvailability.UNVERIFIED
        return if (entries.any { it == fileName }) {
            CoreAvailability.PRESENT
        } else {
            CoreAvailability.MISSING
        }
    }
}

/** De dónde salió la carpeta de núcleos usada en el lanzamiento. */
enum class CoreDirSource {
    CONFIGURED, RETROARCH_CONFIG, DEFAULT_APP_DIR;

    fun labelRes(): Int = when (this) {
        CONFIGURED -> R.string.diag_source_configured
        RETROARCH_CONFIG -> R.string.diag_source_config
        DEFAULT_APP_DIR -> R.string.diag_source_default
    }
}

/** Si se pudo comprobar que el .so del núcleo existe. */
enum class CoreAvailability { PRESENT, MISSING, UNVERIFIED }

/** Carpeta de núcleos elegida y su procedencia. */
data class CoreDirChoice(val dir: String, val source: CoreDirSource)

/** Contenido visible de una carpeta de núcleos. */
data class CoresListing(
    val dir: String,
    val source: CoreDirSource,
    val files: List<String>,
    val readable: Boolean
) {
    val count: Int get() = files.size
}

/** Núcleo resuelto para un paquete de RetroArch concreto. */
data class CoreResolution(
    val packageName: String,
    val fileName: String,
    val coreDir: String,
    val coreDirSource: CoreDirSource,
    val availability: CoreAvailability
) {
    val path: String = RetroArchContract.corePath(coreDir, fileName)

    /** true solo cuando la ruta no se pudo validar desde BYNEX. */
    val unverified: Boolean get() = availability == CoreAvailability.UNVERIFIED
}

/**
 * Resuelve la ruta absoluta del núcleo sin tocar datos privados de RetroArch:
 * prioridad a lo que configure el usuario, luego lo que declare el
 * retroarch.cfg legible, y por último la carpeta predeterminada de la app.
 */
object RetroArchCores {

    fun resolve(
        context: Context,
        packageName: String,
        coreName: String,
        configuredDir: String = Settings.retroarchCoresDir(context)
    ): CoreResolution? {
        val fileName = RetroArchContract.normalizeCoreFileName(coreName) ?: return null
        val choice = resolveDir(configuredDir, packageName)
        return CoreResolution(
            packageName = packageName,
            fileName = fileName,
            coreDir = choice.dir,
            coreDirSource = choice.source,
            // Una carpeta indicada por el usuario que no existe es un error
            // real, no una carpeta ilegible.
            availability = RetroArchContract.inspectCoreDir(
                File(choice.dir),
                fileName,
                strict = choice.source == CoreDirSource.CONFIGURED
            )
        )
    }

    /** Configurada por el usuario → `libretro_directory` legible → predeterminada. */
    fun resolveDir(configuredDir: String, packageName: String): CoreDirChoice {
        val configured = configuredDir.trim()
        if (configured.isNotEmpty()) {
            return CoreDirChoice(configured.trimEnd('/'), CoreDirSource.CONFIGURED)
        }
        val fromConfig = readConfiguredCoreDir(packageName)
        if (fromConfig != null) {
            return CoreDirChoice(fromConfig, CoreDirSource.RETROARCH_CONFIG)
        }
        return CoreDirChoice(
            RetroArchContract.defaultCoreDir(packageName),
            CoreDirSource.DEFAULT_APP_DIR
        )
    }

    /** Lista los `.so` de la carpeta elegida, sin asumir que sea legible. */
    fun listCores(dir: File, source: CoreDirSource): CoresListing {
        val readable = dir.isDirectory && dir.canRead()
        val files = if (readable) {
            dir.listFiles { file -> file.isFile && file.name.endsWith(".so") }
                ?.map { it.name }
                ?.sortedWith(String.CASE_INSENSITIVE_ORDER)
                .orEmpty()
        } else {
            emptyList()
        }
        return CoresListing(dir.absolutePath, source, files, readable)
    }

    /**
     * Núcleos instalados en la carpeta que usa RetroArch. Si la carpeta es
     * privada, devuelve `readable = false` y la lista vacía: la UI muestra
     * entonces los recomendados y permite escribir un nombre.
     */
    fun installedCores(
        context: Context,
        packageName: String,
        configuredDir: String = Settings.retroarchCoresDir(context)
    ): CoresListing {
        val choice = resolveDir(configuredDir, packageName)
        return listCores(File(choice.dir), choice.source)
    }

    /** Lee `libretro_directory` del primer retroarch.cfg legible. */
    private fun readConfiguredCoreDir(packageName: String): String? {
        for (candidate in RetroArchContract.configCandidates(packageName)) {
            val text = runCatching {
                val file = File(candidate)
                if (!file.isFile || !file.canRead()) return@runCatching null
                file.bufferedReader().use { reader -> reader.readText() }
            }.getOrNull() ?: continue
            RetroArchContract.parseLibretroDirectory(text)?.let { return it }
        }
        return null
    }
}
