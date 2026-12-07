package org.bynex.retro

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider

/** Emulador instalado detectado por el launcher. */
data class InstalledEmulator(
    val id: String,
    val label: String,
    val packageName: String,
    val versionName: String?,
    val directRomLaunch: Boolean
)

/** Intent de un adaptador y si transporta la ROM en sus extras. */
data class AdapterIntent(val intent: Intent, val carriesContent: Boolean)

/**
 * Contrato de un emulador. Cada adaptador declara qué paquetes conoce y si
 * puede recibir una ROM directamente o solo abrir su propia biblioteca.
 */
interface EmulatorAdapter {
    val id: String
    val label: String
    val packages: List<String>

    /** true si el intent transporta la ROM; false si solo abre la app. */
    val directRomLaunch: Boolean

    fun installedPackage(pm: PackageManager): String? =
        packages.firstOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }

    fun launchIntent(context: Context, rom: Rom, corePath: String, pkg: String): AdapterIntent?

    /**
     * Igual que [launchIntent], pero con la ruta de contenido ya resuelta
     * (ruta absoluta o `saf://`). Los adaptadores que no distinguen la ignoran.
     */
    fun launchIntentWithContent(
        context: Context,
        rom: Rom,
        corePath: String,
        pkg: String,
        contentPath: String
    ): AdapterIntent? = launchIntent(context, rom, corePath, pkg)
}

/**
 * RetroArch 1.22.2: intent explícito a `RetroActivityFuture` con `ROM` y
 * `LIBRETRO` como rutas absolutas. Ver [RetroArchContract].
 */
object RetroArchAdapter : EmulatorAdapter {
    override val id = "retroarch"
    override val label = "RetroArch"
    override val packages = RetroArchContract.PACKAGES
    override val directRomLaunch = true

    override fun launchIntent(
        context: Context,
        rom: Rom,
        corePath: String,
        pkg: String
    ): AdapterIntent = buildIntent(context, rom, corePath, pkg, rom.file.absolutePath)

    override fun launchIntentWithContent(
        context: Context,
        rom: Rom,
        corePath: String,
        pkg: String,
        contentPath: String
    ): AdapterIntent = buildIntent(context, rom, corePath, pkg, contentPath)

    fun buildIntent(
        context: Context,
        rom: Rom,
        corePath: String,
        pkg: String,
        contentPath: String
    ): AdapterIntent {
        val explicit = Intent(Intent.ACTION_MAIN).apply {
            setClassName(pkg, RetroArchContract.ACTIVITY)
            // RetroArch abre en su propia tarea; NEW_TASK permite lanzarlo
            // también desde un contexto que no es una Activity (pruebas).
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(RetroArchContract.EXTRA_ROM, contentPath)
            putExtra(RetroArchContract.EXTRA_CORE, corePath)
        }
        if (explicit.resolveActivity(context.packageManager) != null) {
            return AdapterIntent(explicit, carriesContent = true)
        }

        // Si el componente cambió en otra versión, se abre la app con los
        // mismos extras, pero se informa como apertura manual: no se puede
        // asegurar que esa versión lea ROM/LIBRETRO.
        val fallback = context.packageManager.getLaunchIntentForPackage(pkg)
        return if (fallback != null) {
            fallback.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(RetroArchContract.EXTRA_ROM, contentPath)
                putExtra(RetroArchContract.EXTRA_CORE, corePath)
            }
            AdapterIntent(fallback, carriesContent = false)
        } else {
            AdapterIntent(explicit, carriesContent = false)
        }
    }
}

/** Lemuroid no expone apertura directa de archivos: solo se abre su app. */
object LemuroidAdapter : EmulatorAdapter {
    override val id = "lemuroid"
    override val label = "Lemuroid"
    override val packages = listOf("com.swordfish.lemuroid")
    override val directRomLaunch = false

    override fun launchIntent(context: Context, rom: Rom, corePath: String, pkg: String): AdapterIntent? =
        context.packageManager.getLaunchIntentForPackage(pkg)
            ?.let { AdapterIntent(it, carriesContent = false) }
}

/** PPSSPP: se abre su biblioteca; la ROM se ofrece por el selector "Abrir con". */
object PpssppAdapter : EmulatorAdapter {
    override val id = "ppsspp"
    override val label = "PPSSPP"
    override val packages = listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold")
    override val directRomLaunch = false

    override fun launchIntent(context: Context, rom: Rom, corePath: String, pkg: String): AdapterIntent? =
        context.packageManager.getLaunchIntentForPackage(pkg)
            ?.let { AdapterIntent(it, carriesContent = false) }
}

/** DuckStation: igual que PPSSPP, sin contrato público de ROM por intent. */
object DuckStationAdapter : EmulatorAdapter {
    override val id = "duckstation"
    override val label = "DuckStation"
    override val packages = listOf("com.github.stenzek.duckstation")
    override val directRomLaunch = false

    override fun launchIntent(context: Context, rom: Rom, corePath: String, pkg: String): AdapterIntent? =
        context.packageManager.getLaunchIntentForPackage(pkg)
            ?.let { AdapterIntent(it, carriesContent = false) }
}

/** Problema de núcleo detectado antes de lanzar. */
enum class CoreProblem { INVALID_NAME, CORE_MISSING, CORE_UNVERIFIED }

/**
 * Resultado de un intento de lanzamiento. `stage` describe solo lo que BYNEX
 * pudo observar; nunca implica que el juego se haya ejecutado.
 */
data class LaunchReport(
    val emulatorId: String,
    val emulatorLabel: String,
    val packageName: String?,
    val direct: Boolean,
    val intentSent: Boolean,
    val core: CoreResolution? = null,
    val coreProblem: CoreProblem? = null,
    /** true si la ROM se envió como ruta SAF, que RetroArch sí puede abrir. */
    val romSaf: Boolean = false
) {
    fun toAttempt(rom: Rom): LaunchAttempt = LaunchAttempt(
        emulatorId = emulatorId,
        packageName = packageName,
        system = rom.system.name,
        romName = rom.file.name,
        coreFile = core?.fileName,
        coreDirSource = core?.coreDirSource?.name,
        coreAvailability = core?.availability?.name,
        stage = if (intentSent) LaunchStage.INTENT_SENT else LaunchStage.RUN_UNCONFIRMED,
        note = when {
            coreProblem != null -> coreProblem.name.lowercase()
            !intentSent -> "intent_no_enviado"
            romSaf -> "rom_saf"
            else -> "rom_path"
        }
    )
}

object EmulatorRegistry {
    val adapters: List<EmulatorAdapter> = listOf(
        RetroArchAdapter,
        LemuroidAdapter,
        PpssppAdapter,
        DuckStationAdapter
    )

    fun detect(pm: PackageManager): List<InstalledEmulator> = buildList {
        for (adapter in adapters) {
            val pkg = adapter.installedPackage(pm) ?: continue
            val version = runCatching { pm.getPackageInfo(pkg, 0).versionName }.getOrNull()
            add(InstalledEmulator(adapter.id, adapter.label, pkg, version, adapter.directRomLaunch))
        }
    }
}

/**
 * Único punto que conoce el contrato de los emuladores.
 *
 * RetroArch se intenta primero porque es el único con lanzamiento directo: el
 * núcleo se resuelve a una ruta absoluta antes de enviar el Intent, y si la
 * ruta no existe se detiene con un diagnóstico en vez de abrir una ventana
 * negra. Si la ruta no se puede verificar (almacenamiento privado de
 * RetroArch), el Intent se envía igual y se informa del límite.
 */
object EmulatorLauncher {
    private const val FILE_PROVIDER_SUFFIX = ".fileprovider"

    /**
     * Comprueba el núcleo sin enviar ningún Intent. Devuelve la resolución solo
     * cuando su disponibilidad es UNVERIFIED (carpeta privada de RetroArch
     * ilegible), que es el caso en el que lanzar puede acabar en pantalla negra
     * sin que BYNEX pueda saber si el núcleo existe.
     */
    fun unverifiedCore(context: Context, coreName: String): CoreResolution? {
        val pkg = RetroArchAdapter.installedPackage(context.packageManager) ?: return null
        val core = RetroArchCores.resolve(context, pkg, coreName) ?: return null
        return if (core.unverified) core else null
    }

    fun launch(context: Context, rom: Rom, coreName: String): LaunchReport? {
        val retroPkg = RetroArchAdapter.installedPackage(context.packageManager)
        if (retroPkg != null) {
            val core = RetroArchCores.resolve(context, retroPkg, coreName)
            if (core == null) {
                return LaunchReport(
                    emulatorId = RetroArchAdapter.id,
                    emulatorLabel = RetroArchAdapter.label,
                    packageName = retroPkg,
                    direct = false,
                    intentSent = false,
                    coreProblem = CoreProblem.INVALID_NAME
                )
            }
            if (core.availability == CoreAvailability.MISSING) {
                return LaunchReport(
                    emulatorId = RetroArchAdapter.id,
                    emulatorLabel = RetroArchAdapter.label,
                    packageName = retroPkg,
                    direct = false,
                    intentSent = false,
                    core = core,
                    coreProblem = CoreProblem.CORE_MISSING
                )
            }
            // RetroArch 1.22.2 solo puede abrir contenido por SAF: una ruta
            // absoluta en `ROM` deja su ventana en negro (ver RetroArchSaf).
            val safRoot = RetroArchSaf.bestRoot(RetroArchSaf.roots(retroPkg), rom.file)
            val contentPath = safRoot?.let { RetroArchSaf.toSafRomPath(it, rom.file) }
                ?: rom.file.absolutePath
            val adapterIntent = RetroArchAdapter.launchIntentWithContent(
                context, rom, core.path, retroPkg, contentPath
            )
            if (start(context, adapterIntent.intent)) {
                val usedSaf = safRoot != null && contentPath.startsWith("saf://")
                return LaunchReport(
                    emulatorId = RetroArchAdapter.id,
                    emulatorLabel = RetroArchAdapter.label,
                    packageName = retroPkg,
                    direct = adapterIntent.carriesContent,
                    intentSent = true,
                    core = core,
                    coreProblem = if (core.unverified) CoreProblem.CORE_UNVERIFIED else null,
                    romSaf = usedSaf
                )
            }
            // El contrato no pudo entregarse: se informa, sin fingir éxito y sin
            // saltar en silencio a otro emulador que tampoco recibiría la ROM.
            return LaunchReport(
                emulatorId = RetroArchAdapter.id,
                emulatorLabel = RetroArchAdapter.label,
                packageName = retroPkg,
                direct = false,
                intentSent = false,
                core = core,
                coreProblem = if (core.unverified) CoreProblem.CORE_UNVERIFIED else null
            )
        }

        for (adapter in EmulatorRegistry.adapters) {
            if (adapter.directRomLaunch) continue
            val pkg = adapter.installedPackage(context.packageManager) ?: continue
            val adapterIntent = adapter.launchIntent(context, rom, coreName, pkg) ?: continue
            if (start(context, adapterIntent.intent)) {
                return LaunchReport(
                    emulatorId = adapter.id,
                    emulatorLabel = adapter.label,
                    packageName = pkg,
                    direct = adapterIntent.carriesContent,
                    intentSent = true
                )
            }
        }
        return null
    }

    /** Abre el emulador sin contenido, como alternativa manual. */
    fun openEmulator(context: Context, adapterId: String = RetroArchAdapter.id): Boolean {
        val adapter = EmulatorRegistry.adapters.firstOrNull { it.id == adapterId }
            ?: return false
        val pkg = adapter.installedPackage(context.packageManager) ?: return false
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return start(context, intent)
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    /** Selector del sistema para abrir la ROM con cualquier app que acepte content://. */
    fun openWith(context: Context, rom: Rom) {
        val uri = try {
            FileProvider.getUriForFile(
                context,
                context.packageName + FILE_PROVIDER_SUFFIX,
                rom.file
            )
        } catch (e: IllegalArgumentException) {
            Toast.makeText(context, R.string.open_with_error, Toast.LENGTH_LONG).show()
            return
        }

        var intent = viewIntent(uri, rom.system.mimeType)
        if (intent.resolveActivity(context.packageManager) == null) {
            intent = viewIntent(uri, "*/*")
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            Toast.makeText(context, R.string.open_with_unavailable, Toast.LENGTH_LONG).show()
            return
        }

        try {
            context.startActivity(
                Intent.createChooser(intent, context.getString(R.string.open_with))
            )
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.open_with_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun viewIntent(uri: Uri, mimeType: String) =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri(null, uri)
        }
}
