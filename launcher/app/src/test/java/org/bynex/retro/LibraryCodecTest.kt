package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCodecTest {

    @Test
    fun `favoritos con espacios acentos y separadores sobreviven al viaje`() {
        val paths = setOf(
            "/storage/emulated/0/roms/nes/Super Mario Bros.nes",
            "/storage/emulated/0/roms/snes/Zero|Mission.sfc",
            "/storage/emulated/0/roms/gb/Pokémon Amarillo.gb"
        )

        val decoded = LibraryCodec.decodePaths(LibraryCodec.encodePaths(paths))

        assertEquals(paths, decoded)
    }

    @Test
    fun `favoritos vacios o nulos se decodifican como conjunto vacio`() {
        assertTrue(LibraryCodec.decodePaths(null).isEmpty())
        assertTrue(LibraryCodec.decodePaths("").isEmpty())
    }

    @Test
    fun `el historial conserva orden y marcas de tiempo`() {
        val entries = listOf(
            HistoryEntry("/roms/nes/a.nes", 1_700_000_000_000),
            HistoryEntry("/roms/snes/b.sfc", 1_700_000_100_000)
        )

        val decoded = LibraryCodec.decodeHistory(LibraryCodec.encodeHistory(entries))

        assertEquals(entries, decoded)
    }

    @Test
    fun `el historial ignora lineas corruptas`() {
        val decoded = LibraryCodec.decodeHistory(
            "sin_separador\n/roms/nes/a.nes|no_es_numero\n/roms/nes/b.nes|123"
        )

        assertEquals(listOf(HistoryEntry("/roms/nes/b.nes", 123)), decoded)
    }

    @Test
    fun `encodePaths elimina duplicados`() {
        val encoded = LibraryCodec.encodePaths(listOf("/a", "/a", "/b"))
        assertEquals(2, LibraryCodec.decodePaths(encoded).size)
    }
}
