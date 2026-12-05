package org.bynex.retro

/**
 * Catálogo de núcleos conocidos para el selector visual.
 *
 * Los nombres se guardan siempre en la forma canónica de Android
 * (`*_libretro_android.so`). Las alternativas son las que el proyecto ha
 * validado o documentado; no se asume que estén instaladas.
 */
object CoreCatalog {

    private val labels: Map<String, String> = mapOf(
        "fceumm_libretro_android.so" to "FCEUmm",
        "mesen_libretro_android.so" to "Mesen",
        "nestopia_libretro_android.so" to "Nestopia UE",
        "quicknes_libretro_android.so" to "QuickNES",
        "snes9x_libretro_android.so" to "Snes9x",
        "snes9x2010_libretro_android.so" to "Snes9x 2010",
        "bsnes_libretro_android.so" to "bsnes",
        "gambatte_libretro_android.so" to "Gambatte",
        "sameboy_libretro_android.so" to "SameBoy",
        "mgba_libretro_android.so" to "mGBA",
        "vba_next_libretro_android.so" to "VBA-M",
        "genesis_plus_gx_libretro_android.so" to "Genesis Plus GX",
        "picodrive_libretro_android.so" to "PicoDrive",
        "pcsx_rearmed_libretro_android.so" to "PCSX-ReARMed",
        "beetle_psx_libretro_android.so" to "Beetle PSX",
        "swanstation_libretro_android.so" to "SwanStation",
        "mupen64plus_next_libretro_android.so" to "Mupen64Plus-Next",
        "parallel_n64_libretro_android.so" to "ParaLLEl N64",
        "melonds_libretro_android.so" to "melonDS",
        "desmume_libretro_android.so" to "DeSmuME",
        "ppsspp_libretro_android.so" to "PPSSPP",
        "flycast_libretro_android.so" to "Flycast"
    )

    private val alternatives: Map<RetroSystem, List<String>> = mapOf(
        RetroSystem.NES to listOf("mesen", "nestopia", "quicknes"),
        RetroSystem.SNES to listOf("snes9x2010", "bsnes"),
        RetroSystem.GB to listOf("sameboy"),
        RetroSystem.GBA to listOf("vba_next"),
        RetroSystem.MEGADRIVE to listOf("picodrive"),
        RetroSystem.PSX to listOf("beetle_psx", "swanstation"),
        RetroSystem.N64 to listOf("parallel_n64"),
        RetroSystem.NDS to listOf("desmume"),
        RetroSystem.PSP to emptyList(),
        RetroSystem.DREAMCAST to emptyList()
    )

    /** Recomendado del sistema primero, luego las alternativas, sin repetir. */
    fun options(system: RetroSystem): List<String> =
        (listOf(system.core) + alternatives[system].orEmpty())
            .mapNotNull { RetroArchContract.normalizeCoreFileName(it) }
            .distinct()

    /** Nombre legible; si no está en el catálogo, se limpia el nombre de archivo. */
    fun label(fileName: String): String {
        val canonical = RetroArchContract.normalizeCoreFileName(fileName) ?: return fileName
        return labels[canonical]
            ?: canonical
                .removeSuffix(RetroArchContract.CORE_SUFFIX)
                .removeSuffix("_libretro")
                .replace('_', ' ')
                .trim()
                .ifBlank { canonical }
    }
}
