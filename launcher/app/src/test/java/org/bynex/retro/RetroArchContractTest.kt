package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Regresiones del contrato de RetroArch. La causa de la pantalla negra fue
 * enviar `LIBRETRO` como nombre suelto (`mesen_libretro_android.so`) en lugar
 * de una ruta absoluta a un archivo: RetroArch la descarta y arranca sin núcleo.
 */
class RetroArchContractTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    @Test
    fun `el componente y los extras son los documentados`() {
        assertEquals(
            "com.retroarch.browser.retroactivity.RetroActivityFuture",
            RetroArchContract.ACTIVITY
        )
        assertEquals("ROM", RetroArchContract.EXTRA_ROM)
        assertEquals("LIBRETRO", RetroArchContract.EXTRA_CORE)
        assertEquals(
            listOf("com.retroarch", "com.retroarch.aarch64", "com.retroarch.ra32"),
            RetroArchContract.PACKAGES
        )
    }

    @Test
    fun `normaliza cualquier forma de nombre de nucleo`() {
        val esperado = "fceumm_libretro_android.so"
        assertEquals(esperado, RetroArchContract.normalizeCoreFileName("fceumm"))
        assertEquals(esperado, RetroArchContract.normalizeCoreFileName("fceumm_libretro"))
        assertEquals(esperado, RetroArchContract.normalizeCoreFileName("fceumm_libretro.so"))
        assertEquals(esperado, RetroArchContract.normalizeCoreFileName(esperado))
        assertEquals(
            esperado,
            RetroArchContract.normalizeCoreFileName("/data/user/0/com.retroarch/cores/$esperado")
        )
        assertEquals(
            "genesis_plus_gx_libretro_android.so",
            RetroArchContract.normalizeCoreFileName("genesis_plus_gx")
        )
        // Un .so fuera de la convención se respeta tal cual.
        assertEquals("mycore.so", RetroArchContract.normalizeCoreFileName("/x/mycore.so"))
        assertNull(RetroArchContract.normalizeCoreFileName("   "))
        assertNull(RetroArchContract.normalizeCoreFileName("/"))
    }

    @Test
    fun `la carpeta por defecto es la forma aceptada por RetroArch 1_22_2`() {
        val dir = RetroArchContract.defaultCoreDir("com.retroarch")
        assertEquals("/data/user/0/com.retroarch/cores", dir)
        // /data/data/... es rechazada por RetroArch desde noviembre de 2026.
        assertFalse(dir.contains("/data/data/"))
    }

    @Test
    fun `la ruta del nucleo es absoluta y con separador unico`() {
        assertEquals(
            "/data/user/0/com.retroarch/cores/fceumm_libretro_android.so",
            RetroArchContract.corePath("/data/user/0/com.retroarch/cores/", "fceumm_libretro_android.so")
        )
        assertEquals(
            "/sdcard/RetroArch/cores/fceumm_libretro_android.so",
            RetroArchContract.corePath("/sdcard/RetroArch/cores", "fceumm_libretro_android.so")
        )
    }

    @Test
    fun `lee libretro_directory solo si es una ruta absoluta`() {
        val configurado = """
            # comentario
            libretro_directory = "/sdcard/RetroArch/cores"
            libretro_info_path = "/sdcard/RetroArch/info"
        """.trimIndent()
        assertEquals(
            "/sdcard/RetroArch/cores",
            RetroArchContract.parseLibretroDirectory(configurado)
        )

        assertEquals(
            "/data/user/0/com.retroarch/cores",
            RetroArchContract.parseLibretroDirectory("libretro_directory=\"/data/user/0/com.retroarch/cores\"")
        )
        // Rutas relativas o con ~ dependen del entorno de RetroArch.
        assertNull(RetroArchContract.parseLibretroDirectory("libretro_directory = \"~/cores\""))
        assertNull(RetroArchContract.parseLibretroDirectory("libretro_directory = cores"))
        assertNull(RetroArchContract.parseLibretroDirectory("libretro_directory = \"\""))
        assertNull(RetroArchContract.parseLibretroDirectory("video_vsync = \"true\""))
    }

    @Test
    fun `distingue nucleo presente ausente y no verificable`() {
        val dir = temp.newFolder("cores")
        File(dir, "fceumm_libretro_android.so").writeText("so")

        assertEquals(
            CoreAvailability.PRESENT,
            RetroArchContract.inspectCoreDir(dir, "fceumm_libretro_android.so")
        )
        assertEquals(
            CoreAvailability.MISSING,
            RetroArchContract.inspectCoreDir(dir, "mesen_libretro_android.so")
        )

        // Carpeta inexistente: no verificable por defecto para no bloquear el
        // lanzamiento, pero error real si el usuario la indicó explícitamente.
        val ausente = File(temp.root, "no_existe")
        assertEquals(
            CoreAvailability.UNVERIFIED,
            RetroArchContract.inspectCoreDir(ausente, "fceumm_libretro_android.so")
        )
        assertEquals(
            CoreAvailability.MISSING,
            RetroArchContract.inspectCoreDir(ausente, "fceumm_libretro_android.so", strict = true)
        )
    }

    @Test
    fun `nes usa fceumm y cada sistema mantiene su nucleo recomendado`() {
        assertEquals("fceumm_libretro_android.so", RetroSystem.NES.core)
        assertEquals("snes9x_libretro_android.so", RetroSystem.SNES.core)
        assertEquals("gambatte_libretro_android.so", RetroSystem.GB.core)
        assertEquals("mgba_libretro_android.so", RetroSystem.GBA.core)
        assertEquals("genesis_plus_gx_libretro_android.so", RetroSystem.MEGADRIVE.core)
        assertEquals("pcsx_rearmed_libretro_android.so", RetroSystem.PSX.core)
        assertEquals("mupen64plus_next_libretro_android.so", RetroSystem.N64.core)
        assertEquals("ppsspp_libretro_android.so", RetroSystem.PSP.core)
        assertEquals("flycast_libretro_android.so", RetroSystem.DREAMCAST.core)
    }
}
