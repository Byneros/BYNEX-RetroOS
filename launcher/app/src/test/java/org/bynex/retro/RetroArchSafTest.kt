package org.bynex.retro

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetroArchSafTest {

    private val treeUri =
        "content://com.android.externalstorage.documents/tree/primary%3ABYNEX%2FROMs%2Fnes"

    private val safPath =
        "saf://content:%2F%2Fcom.android.externalstorage.documents%2Ftree%2Fprimary%253ABYNEX%252FROMs%252Fnes/Spacegulls-1.1.nes"

    private val root = SafRoot(
        treeUri = treeUri,
        docId = "primary:BYNEX/ROMs/nes",
        filesystemPath = "/storage/emulated/0/BYNEX/ROMs/nes"
    )

    /** Contenido real de content_history.lpl en el Redmi 10 (2026-12-07). */
    private val playlist = """
        {
          "version": "1.5",
          "items": [
            {
              "path": "$safPath",
              "label": "",
              "core_path": "/data/user/0/com.retroarch/cores/fceumm_libretro_android.so",
              "core_name": "Nintendo - NES / Famicom (FCEUmm)"
            }
          ]
        }
    """

    @Test
    fun `decodifica la ruta saf observada en el dispositivo`() {
        val parsed = RetroArchSaf.parse(safPath)
        assertEquals(treeUri, parsed?.treeUri)
        assertEquals("primary:BYNEX/ROMs/nes", parsed?.docId)
        assertEquals("Spacegulls-1.1.nes", parsed?.relativePath)
    }

    @Test
    fun `rechaza rutas que no son saf`() {
        assertNull(RetroArchSaf.parse("/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes"))
        assertNull(RetroArchSaf.parse("content://otro/proveedor/tree/x"))
    }

    @Test
    fun `traduce docId primary a almacenamiento interno`() {
        assertEquals(
            "/storage/emulated/0/BYNEX/ROMs/nes",
            RetroArchSaf.filesystemPath("primary:BYNEX/ROMs/nes")
        )
        assertEquals("/storage/emulated/0", RetroArchSaf.filesystemPath("primary:"))
    }

    @Test
    fun `no adivina el volumen de una tarjeta extraible`() {
        assertNull(RetroArchSaf.filesystemPath("1A2B-3C4D:ROMs/nes"))
    }

    @Test
    fun `construye exactamente la ruta que RetroArch acepta`() {
        assertEquals(
            safPath,
            RetroArchSaf.toSafRomPath(root, "/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes")
        )
    }

    @Test
    fun `codifica por ciento y barra dejando intacto el dos puntos`() {
        assertEquals(
            "content:%2F%2Fcom.android.externalstorage.documents%2Ftree%2Fprimary%253ABYNEX",
            RetroArchSaf.encode(
                "content://com.android.externalstorage.documents/tree/primary%3ABYNEX"
            )
        )
    }

    @Test
    fun `conserva el tramo relativo sin codificar`() {
        val expected = "saf://" +
            RetroArchSaf.encode(treeUri) +
            "/My Game (USA).nes"
        assertEquals(
            expected,
            RetroArchSaf.toSafRomPath(root, "/storage/emulated/0/BYNEX/ROMs/nes/My Game (USA).nes")
        )
    }

    @Test
    fun `no construye ruta para archivos fuera de la raiz`() {
        assertNull(RetroArchSaf.toSafRomPath(root, "/storage/emulated/0/BYNEX/ROMs/snes/game.sfc"))
        assertNull(RetroArchSaf.toSafRomPath(root, "/storage/emulated/0/BYNEX/ROMs/nes"))
    }

    @Test
    fun `extrae la raiz de las listas de reproduccion`() {
        val roots = RetroArchSaf.rootsFromPlaylists(listOf(playlist, playlist))
        assertEquals(1, roots.size)
        assertEquals("primary:BYNEX/ROMs/nes", roots[0].docId)
        assertEquals("/storage/emulated/0/BYNEX/ROMs/nes", roots[0].filesystemPath)
    }

    @Test
    fun `elige la raiz mas especifica`() {
        val general = SafRoot(
            treeUri = "content://com.android.externalstorage.documents/tree/primary%3ABYNEX",
            docId = "primary:BYNEX",
            filesystemPath = "/storage/emulated/0/BYNEX"
        )
        val best = RetroArchSaf.bestRoot(
            listOf(root, general),
            "/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes"
        )
        assertEquals(root, best)
    }

    @Test
    fun `sin raiz no hay ruta saf`() {
        assertNull(
            RetroArchSaf.bestRoot(listOf(root), "/storage/emulated/0/BYNEX/ROMs/snes/game.sfc")
        )
        assertTrue(RetroArchSaf.rootsFromPlaylists(emptyList()).isEmpty())
    }
}
