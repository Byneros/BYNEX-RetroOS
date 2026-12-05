package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Los overrides por juego guardan una ruta absoluta: la clave de preferencias y
 * el valor exportado deben sobrevivir a espacios, acentos, separadores y al
 * formato `CLAVE=valor` del archivo de configuración.
 */
class CoreOverrideKeysTest {

    private val path = "/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls 1.1 (ñ).nes"

    @Test
    fun `la clave de preferencias recupera la ruta exacta`() {
        val key = CoreOverrideKeys.key(path)
        assertTrue(key.startsWith("core_rom_"))
        assertFalse(key.contains("/"))
        assertFalse(key.contains(" "))
        assertEquals(path, CoreOverrideKeys.pathOf(key))
    }

    @Test
    fun `no confunde claves de sistema con claves por juego`() {
        assertNull(CoreOverrideKeys.pathOf("core_nes"))
        assertNull(CoreOverrideKeys.pathOf("favorites"))
    }

    @Test
    fun `el valor exportado recupera ruta y nucleo`() {
        val value = CoreOverrideKeys.encode(path) + CoreOverrideKeys.EXPORT_SEPARATOR +
            "fceumm_libretro_android.so"

        assertEquals(path, CoreOverrideKeys.pathFromExportValue(value))
        assertEquals(
            "fceumm_libretro_android.so",
            CoreOverrideKeys.coreFromExportValue(value)
        )
    }

    @Test
    fun `el valor exportado no contiene separadores del formato clave valor`() {
        val value = CoreOverrideKeys.encode(path) + CoreOverrideKeys.EXPORT_SEPARATOR +
            "fceumm_libretro_android.so"
        assertFalse(value.contains("="))
        assertFalse(value.contains("\n"))
        assertFalse(value.contains("/"))
    }
}
