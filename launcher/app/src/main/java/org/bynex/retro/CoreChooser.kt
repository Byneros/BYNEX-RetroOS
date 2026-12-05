package org.bynex.retro

import android.app.Activity
import android.app.AlertDialog
import android.widget.EditText
import android.widget.Toast

/**
 * Selector visual de núcleos para un sistema (o un juego concreto).
 *
 * Fuente de la lista, en orden:
 * 1. Núcleos `.so` realmente presentes en la carpeta que usa RetroArch
 *    (configurada en BYNEX → `libretro_directory` legible → predeterminada).
 * 2. Si esa carpeta es privada o no existe, los núcleos recomendados del
 *    sistema ([CoreCatalog]).
 * 3. El valor actual, para no perderlo.
 *
 * Siempre se ofrece «Escribir otro nombre…» y, si el valor actual difiere del
 * predeterminado, «Restaurar predeterminado» (`onSelected(null)`).
 */
object CoreChooser {

    fun show(
        activity: Activity,
        system: RetroSystem,
        current: String,
        defaultCore: String,
        onSelected: (String?) -> Unit
    ) {
        val pkg = RetroArchAdapter.installedPackage(activity.packageManager)
        val listing = pkg?.let { RetroArchCores.installedCores(activity, it) }
        val currentFile = RetroArchContract.normalizeCoreFileName(current)
        val defaultFile = RetroArchContract.normalizeCoreFileName(defaultCore)
        val showInstalled = listing?.readable == true

        val candidates = buildList {
            currentFile?.let { add(it) }
            if (showInstalled) {
                addAll(listing?.files.orEmpty())
            } else {
                addAll(CoreCatalog.options(system))
            }
            defaultFile?.let { add(it) }
        }.distinct()

        val installed = listing?.files?.toSet().orEmpty()
        val labels = candidates.map { file ->
            buildString {
                append(CoreCatalog.label(file))
                if (file == currentFile) append("  ✓")
                if (showInstalled && file !in installed) append(" (no instalado)")
            }
        }.toMutableList()
        labels += activity.getString(R.string.core_pick_other)
        val resetIndex = if (currentFile != defaultFile) {
            labels += activity.getString(R.string.core_pick_reset)
            labels.lastIndex
        } else {
            -1
        }

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.cores_title, system.label))
            .setMessage(message(activity, pkg, listing))
            .setItems(labels.toTypedArray()) { _, which ->
                when {
                    which < candidates.size -> onSelected(candidates[which])
                    which == candidates.size ->
                        promptCustom(activity, system, currentFile, defaultFile, onSelected)
                    which == resetIndex -> onSelected(null)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun message(activity: Activity, pkg: String?, listing: CoresListing?): String =
        when {
            pkg == null -> activity.getString(R.string.core_pick_no_retroarch)
            listing == null || !listing.readable ->
                activity.getString(R.string.core_pick_unreadable, listing?.dir.orEmpty())
            else -> activity.getString(
                R.string.core_pick_installed,
                listing.count,
                listing.dir,
                activity.getString(listing.source.labelRes())
            )
        }

    private fun promptCustom(
        activity: Activity,
        system: RetroSystem,
        currentFile: String?,
        defaultFile: String?,
        onSelected: (String?) -> Unit
    ) {
        val input = EditText(activity).apply {
            setText(currentFile.orEmpty())
            hint = defaultFile ?: activity.getString(R.string.core_hint)
            setSelection(text.length)
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.cores_title, system.label))
            .setMessage(activity.getString(R.string.core_normalization))
            .setView(input)
            .setPositiveButton(R.string.save) { _, _ ->
                val normalized = RetroArchContract.normalizeCoreFileName(input.text.toString())
                if (normalized == null) {
                    Toast.makeText(activity, R.string.core_invalid_saved, Toast.LENGTH_LONG)
                        .show()
                } else {
                    onSelected(normalized)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
