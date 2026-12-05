package org.bynex.retro

/**
 * Generación de escaneos.
 *
 * Cada escaneo recibe un número al empezar y solo puede publicar su resultado
 * si sigue siendo el más reciente. Protege contra condiciones de carrera entre
 * la actividad y el hilo de escaneo (por ejemplo, un escaneo lento que termina
 * después de que el usuario ya cambió de carpeta o pulsó «Actualizar»).
 */
class ScanGeneration {
    private var current = 0

    @Synchronized
    fun next(): Int {
        current += 1
        return current
    }

    @Synchronized
    fun isCurrent(generation: Int): Boolean = generation == current

    /** Descarta cualquier resultado pendiente (por ejemplo, al destruir la UI). */
    @Synchronized
    fun invalidate() {
        current += 1
    }
}
