package org.bynex.retro

import java.io.File

/**
 * Sistemas soportados por el launcher.
 *
 * `folder` es la subcarpeta dentro de la raíz de ROMs, `core` el identificador
 * que RetroArch espera en el extra LIBRETRO y `mimeType` el tipo usado al
 * compartir la ROM por content:// con el selector "Abrir con".
 *
 * Los sistemas marcados como EXPERIMENTAL no se prometen estables: existen en
 * la biblioteca para poder medirlos en el dispositivo real.
 */
enum class RetroSystem(
    val folder: String,
    val label: String,
    val core: String,
    val mimeType: String,
    private val extensions: Set<String>,
    val experimental: Boolean = false
) {
    NES("nes", "NES", "fceumm_libretro_android.so", "application/x-nes-rom", setOf("nes", "unf", "unif")),
    SNES("snes", "SNES", "snes9x_libretro_android.so", "application/x-snes-rom", setOf("sfc", "smc")),
    GB("gb", "Game Boy / Color", "gambatte_libretro_android.so", "application/x-gameboy-rom", setOf("gb", "gbc")),
    GBA("gba", "GBA", "mgba_libretro_android.so", "application/x-gba-rom", setOf("gba")),
    MEGADRIVE("megadrive", "Mega Drive", "genesis_plus_gx_libretro_android.so", "application/x-genesis-rom", setOf("md", "gen", "smd", "bin")),
    PSX("psx", "PlayStation", "pcsx_rearmed_libretro_android.so", "application/x-playstation-rom", setOf("cue", "chd", "pbp", "m3u")),
    N64("n64", "Nintendo 64", "mupen64plus_next_libretro_android.so", "application/x-n64-rom", setOf("z64", "n64", "v64"), experimental = true),
    NDS("nds", "Nintendo DS", "melonds_libretro_android.so", "application/x-nds-rom", setOf("nds"), experimental = true),
    PSP("psp", "PSP", "ppsspp_libretro_android.so", "application/x-psp-rom", setOf("iso", "cso", "chd"), experimental = true),
    DREAMCAST("dreamcast", "Dreamcast", "flycast_libretro_android.so", "application/x-dreamcast-rom", setOf("gdi", "cdi", "chd"), experimental = true);

    fun accepts(file: File): Boolean =
        file.isFile && file.extension.lowercase() in extensions
}
