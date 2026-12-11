package com.ponteabrillar.medidor

import android.content.Context
import java.io.File

/**
 * Guarda el último error no controlado y lo muestra al volver a abrir la app,
 * para poder ver la causa exacta de un cierre inesperado.
 */
object CrashLog {
    private const val FILE_NAME = "last_crash.txt"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                File(appContext.filesDir, FILE_NAME)
                    .writeText(throwable.stackTraceToString().take(4000))
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** Devuelve el texto del último cierre (si lo hubo) y borra el registro. */
    fun readAndClear(context: Context): String? {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return null
        val text = runCatching { file.readText() }.getOrNull()
        file.delete()
        return text
    }
}
