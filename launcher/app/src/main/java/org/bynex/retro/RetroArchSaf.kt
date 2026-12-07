package org.bynex.retro

import java.io.File
import java.net.URLDecoder

/**
 * Raíz SAF (Storage Access Framework) que RetroArch tiene concedida, con su
 * carpeta equivalente en el almacenamiento compartido.
 *
 * `treeUri` conserva la forma que RetroArch guarda en sus listas de
 * reproducción, por ejemplo:
 *
 *     content://com.android.externalstorage.documents/tree/primary%3ABYNEX%2FROMs%2Fnes
 *
 * `docId` es el identificador del documento ya decodificado
 * (`primary:BYNEX/ROMs/nes`).
 */
data class SafRoot(
    val treeUri: String,
    val docId: String,
    val filesystemPath: String
)

/** Ruta SAF de un contenido concreto dentro de una raíz concedida. */
data class SafRomPath(
    val treeUri: String,
    val docId: String,
    val relativePath: String
)

/**
 * Compatibilidad de lanzamiento con RetroArch sobre almacenamiento con ámbito
 * (Android 11+).
 *
 * RetroArch 1.22.2 no solicita ningún permiso de almacenamiento: solo lee
 * contenido a través de SAF, con una concesión por carpeta que el usuario
 * otorga en su propio selector. Pasar `/storage/emulated/0/...` en el extra
 * `ROM` deja la actividad en negro porque RetroArch no puede abrir esa ruta.
 * Comprobado en `selene` (Android 13) el 2026-12-07:
 *
 * - `ROM=/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes` → pantalla negra.
 * - `ROM=saf://content:%2F%2F…tree%2Fprimary%253ABYNEX%252FROMs%252Fnes/Spacegulls-1.1.nes`
 *   → juego en pantalla.
 *
 * RetroArch publica cada contenido abierto en
 * `Android/media/<pkg>/RetroArch/playlists`, que BYNEX puede leer. De ahí se
 * recuperan las raíces concedidas y se construye la ruta SAF exacta. Si no hay
 * ninguna raíz que cubra la ROM, se conserva la ruta absoluta: puede funcionar
 * en builds de RetroArch con acceso a almacenamiento o en Android 10 o anterior.
 */
object RetroArchSaf {
    private const val SAF_PREFIX = "saf://"
    private const val PROVIDER = "com.android.externalstorage.documents"
    private const val TREE_SEGMENT = "/tree/"
    private const val PRIMARY_ROOT = "/storage/emulated/0"
    private const val PRIMARY_VOLUME = "primary"
    private const val MAX_PLAYLIST_BYTES = 4L * 1024 * 1024

    /** Carpetas de listas de reproducción de RetroArch, de más a menos probable. */
    fun playlistDirs(packageName: String): List<File> = listOf(
        File("/storage/emulated/0/Android/media/$packageName/RetroArch/playlists"),
        File("/sdcard/Android/media/$packageName/RetroArch/playlists")
    )

    /**
     * Raíces SAF que RetroArch ya usó, ordenadas de la más específica a la más
     * general. Solo lectura; nunca modifica las listas de RetroArch.
     */
    fun roots(packageName: String = "com.retroarch"): List<SafRoot> {
        val texts = mutableListOf<String>()
        for (dir in playlistDirs(packageName)) {
            if (!runCatching { dir.isDirectory && dir.canRead() }.getOrDefault(false)) continue
            val files = runCatching {
                dir.walkTopDown()
                    .maxDepth(2)
                    .filter { it.isFile && it.extension.equals("lpl", ignoreCase = true) }
                    .take(50)
                    .toList()
            }.getOrDefault(emptyList())
            for (file in files) {
                if (!runCatching { file.length() in 1..MAX_PLAYLIST_BYTES }.getOrDefault(false)) continue
                runCatching { file.readText() }.getOrNull()?.let(texts::add)
            }
        }
        return rootsFromPlaylists(texts)
    }

    /** Extrae raíces de una o varias listas de reproducción (JSON de RetroArch). */
    fun rootsFromPlaylists(texts: List<String>): List<SafRoot> {
        val roots = LinkedHashMap<String, SafRoot>()
        for (text in texts) {
            var index = 0
            while (index < text.length) {
                val start = text.indexOf("\"$SAF_PREFIX", index)
                if (start < 0) break
                val valueStart = start + 1
                val end = text.indexOf('"', valueStart)
                if (end < 0) break
                val raw = text.substring(valueStart, end)
                index = end + 1
                val parsed = parse(raw) ?: continue
                val path = filesystemPath(parsed.docId) ?: continue
                roots.putIfAbsent(
                    parsed.treeUri,
                    SafRoot(parsed.treeUri, parsed.docId, path)
                )
            }
        }
        return roots.values.sortedByDescending { it.filesystemPath.length }
    }

    /**
     * Decodifica una ruta `saf://` producida por RetroArch. Devuelve null si no
     * es SAF o si el proveedor no es el de almacenamiento externo.
     */
    fun parse(raw: String): SafRomPath? {
        if (!raw.startsWith(SAF_PREFIX)) return null
        val rest = raw.removePrefix(SAF_PREFIX)
        val separator = rest.indexOf('/')
        val encodedTree = if (separator < 0) rest else rest.substring(0, separator)
        val relative = if (separator < 0) "" else rest.substring(separator + 1)
        val treeUri = decode(encodedTree) ?: return null
        val marker = "$PROVIDER$TREE_SEGMENT"
        if (!treeUri.startsWith("content://$marker")) return null
        val encodedDocId = treeUri.substringAfter(TREE_SEGMENT)
        if (encodedDocId.isEmpty()) return null
        val docId = decode(encodedDocId) ?: return null
        return SafRomPath(treeUri, docId, relative)
    }

    /**
     * Traduce el `docId` de almacenamiento externo a una ruta de archivo.
     * Solo se resuelve el volumen `primary`; un volumen extraíble no se puede
     * convertir de forma fiable y se descarta en lugar de adivinar.
     */
    fun filesystemPath(docId: String): String? {
        val volume = docId.substringBefore(':', missingDelimiterValue = "")
        if (volume != PRIMARY_VOLUME) return null
        val inner = docId.substringAfter(':', missingDelimiterValue = "").trim('/')
        return if (inner.isEmpty()) PRIMARY_ROOT else "$PRIMARY_ROOT/$inner"
    }

    /**
     * Construye la ruta `saf://` de [rom] dentro de [root], o null si la ROM no
     * está dentro de esa raíz. El tramo relativo se deja sin codificar, igual
     * que lo guarda RetroArch.
     */
    fun toSafRomPath(root: SafRoot, rom: File): String? = toSafRomPath(root, rom.absolutePath)

    /** Variante por ruta, independiente del sistema de archivos anfitrión. */
    fun toSafRomPath(root: SafRoot, romPath: String): String? {
        val base = normalize(root.filesystemPath).trimEnd('/')
        val path = normalize(romPath)
        if (base.isEmpty()) return null
        if (!path.startsWith("$base/")) return null
        val relative = path.removePrefix("$base/").trimStart('/')
        if (relative.isEmpty()) return null
        return "$SAF_PREFIX${encode(root.treeUri)}/$relative"
    }

    /**
     * Raíz que cubre la ROM, prefiriendo la carpeta más específica (la que
     * RetroArch realmente tiene concedida).
     */
    fun bestRoot(roots: List<SafRoot>, rom: File): SafRoot? =
        bestRoot(roots, rom.absolutePath)

    fun bestRoot(roots: List<SafRoot>, romPath: String): SafRoot? =
        roots.firstOrNull { toSafRomPath(it, romPath) != null }

    /**
     * Codificación de RetroArch: `%` → `%25` y `/` → `%2F`, dejando `:` intacto.
     * Ejemplo: `content://p/tree/primary%3AA` → `content:%2F%2Fp%2Ftree%2Fprimary%253AA`.
     */
    fun encode(value: String): String =
        value.replace("%", "%25").replace("/", "%2F")

    private fun decode(value: String): String? =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()

    private fun normalize(path: String): String = path.replace('\\', '/')
}
