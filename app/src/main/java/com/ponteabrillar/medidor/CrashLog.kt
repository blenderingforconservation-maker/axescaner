package com.ponteabrillar.medidor

import android.content.Context
import java.io.File

/**
 * Diagnóstico de cierres:
 * - Errores Java no controlados se guardan con su stack trace.
 * - Los pasos del arranque (rastro) se guardan en disco. Si el cierre es nativo
 *   (no pasa por Java), el último paso indica dónde murió la app.
 */
object CrashLog {
    private const val CRASH_FILE = "last_crash.txt"
    private const val TRACE_FILE = "trace.txt"
    private const val AR_STARTED = "resume"
    private const val FIRST_FRAME = "frame"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                File(appContext.filesDir, CRASH_FILE)
                    .writeText(throwable.stackTraceToString().take(4000))
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** Devuelve el stack trace del último error Java (si lo hubo) y borra el registro. */
    fun readAndClear(context: Context): String? {
        val file = File(context.filesDir, CRASH_FILE)
        if (!file.exists()) return null
        val text = runCatching { file.readText() }.getOrNull()
        file.delete()
        return text
    }

    /** Añade un paso al rastro del arranque actual. */
    fun trace(context: Context, step: String) {
        runCatching { File(context.filesDir, TRACE_FILE).appendText("$step\n") }
    }

    /**
     * Si el arranque anterior llegó a iniciar AR pero nunca dibujó la cámara,
     * devuelve sus pasos. Borra el rastro para no mezclarlo con el arranque actual.
     */
    fun previousRunTrace(context: Context): String? {
        val file = File(context.filesDir, TRACE_FILE)
        if (!file.exists()) return null
        val text = runCatching { file.readText() }.getOrNull()
        file.delete()
        if (text == null || !text.contains(AR_STARTED) || text.contains(FIRST_FRAME)) return null
        return "Pasos del arranque anterior (el último es donde se cerró):\n$text"
    }
}
