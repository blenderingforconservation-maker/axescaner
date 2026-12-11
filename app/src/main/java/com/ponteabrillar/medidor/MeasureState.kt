package com.ponteabrillar.medidor

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.sqrt

enum class Mode { DISTANCE, AREA, SCAN }

/** Punto en el espacio real (metros), respecto al origen de la sesión AR. */
data class P3(val x: Float, val y: Float, val z: Float)

/**
 * Estado compartido entre el motor AR (hilo GL) y la interfaz (hilo principal).
 * Todos los flujos son seguros para escribir desde cualquier hilo.
 */
class MeasureState {
    val mode = MutableStateFlow(Mode.DISTANCE)
    val points = MutableStateFlow<List<P3>>(emptyList())
    val screenPoints = MutableStateFlow<List<Offset?>>(emptyList())
    val trackingOk = MutableStateFlow(false)
    val surfaceAtCenter = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    // Escaneo (nube de puntos)
    val recording = MutableStateFlow(false)
    val scanCount = MutableStateFlow(0)
    val depthSupported = MutableStateFlow(true)
    val scan = ScanBuffer()

    @Volatile var viewWidth = 1f
    @Volatile var viewHeight = 1f

    private val taps = ConcurrentLinkedQueue<Offset>()

    fun tap(x: Float, y: Float) {
        taps.add(Offset(x, y))
    }

    fun tapCenter() {
        tap(viewWidth / 2f, viewHeight / 2f)
    }

    fun pollTaps(): List<Offset> {
        val out = ArrayList<Offset>()
        while (true) out.add(taps.poll() ?: break)
        return out
    }

    fun addPoint(p: P3) {
        if (mode.value == Mode.SCAN) return
        points.update { current ->
            // En distancia, tras dos puntos se empieza una nueva medición.
            if (mode.value == Mode.DISTANCE && current.size >= 2) listOf(p) else current + p
        }
    }

    fun undo() {
        points.update { it.dropLast(1) }
    }

    fun clear() {
        points.value = emptyList()
    }

    fun setMode(newMode: Mode) {
        mode.value = newMode
        recording.value = false
        clear()
    }

    fun toggleRecording() {
        if (mode.value == Mode.SCAN) recording.value = !recording.value
    }

    fun clearScan() {
        recording.value = false
        scan.clear()
        scanCount.value = 0
    }
}

/** Acumula puntos 3D del escaneo. Thread-safe. */
class ScanBuffer {
    private var data = FloatArray(3 * 100_000)
    private var n = 0

    @Synchronized
    fun add(x: Float, y: Float, z: Float) {
        if (n >= MAX_POINTS) return
        if ((n + 1) * 3 > data.size) data = data.copyOf(data.size * 2)
        val i = n * 3
        data[i] = x
        data[i + 1] = y
        data[i + 2] = z
        n++
    }

    @Synchronized
    fun count(): Int = n

    /** Copia de los puntos actuales: (coordenadas xyz intercaladas, número de puntos). */
    @Synchronized
    fun copyOf(): Pair<FloatArray, Int> = data.copyOf(n * 3) to n

    @Synchronized
    fun clear() {
        n = 0
    }

    companion object {
        const val MAX_POINTS = 1_500_000
    }
}

fun distance(a: P3, b: P3): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    val dz = a.z - b.z
    return sqrt(dx * dx + dy * dy + dz * dz)
}

/** Área de un polígono 3D (método de Newell). Válido para puntos coplanares. */
fun polygonArea(pts: List<P3>): Float {
    if (pts.size < 3) return 0f
    var nx = 0.0
    var ny = 0.0
    var nz = 0.0
    for (i in pts.indices) {
        val a = pts[i]
        val b = pts[(i + 1) % pts.size]
        nx += (a.y - b.y).toDouble() * (a.z + b.z)
        ny += (a.z - b.z).toDouble() * (a.x + b.x)
        nz += (a.x - b.x).toDouble() * (a.y + b.y)
    }
    return (0.5 * sqrt(nx * nx + ny * ny + nz * nz)).toFloat()
}

fun formatLength(meters: Float): String =
    if (meters < 1f) String.format("%.1f cm", meters * 100f)
    else String.format("%.2f m", meters)

fun formatArea(squareMeters: Float): String =
    if (squareMeters < 1f) String.format("%.0f cm²", squareMeters * 10_000f)
    else String.format("%.2f m²", squareMeters)
