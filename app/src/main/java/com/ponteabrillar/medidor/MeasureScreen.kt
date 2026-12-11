package com.ponteabrillar.medidor

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Recording = Color(0xFFC62828)

/** Pantalla principal: visor de cámara con mira, puntos, resultado y controles. */
@Composable
fun MeasureScreen(state: MeasureState, engine: ArEngine) {
    // Inicia/pausa la sesión AR según la visibilidad de la pantalla.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> engine.resume()
                Lifecycle.Event.ON_PAUSE -> engine.pause()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val mode by state.mode.collectAsState()
    val points by state.points.collectAsState()
    val screen by state.screenPoints.collectAsState()
    val tracking by state.trackingOk.collectAsState()
    val onSurface by state.surfaceAtCenter.collectAsState()
    val error by state.error.collectAsState()
    val recording by state.recording.collectAsState()
    val scanCount by state.scanCount.collectAsState()
    val depthOk by state.depthSupported.collectAsState()

    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)

    val value: Float? = when (mode) {
        Mode.DISTANCE -> if (points.size >= 2) distance(points[0], points[1]) else null
        Mode.AREA -> if (points.size >= 3) polygonArea(points) else null
        Mode.SCAN -> null
    }

    val modeLabel = stringResource(
        when (mode) {
            Mode.DISTANCE -> R.string.mode_distance
            Mode.AREA -> R.string.mode_area
            Mode.SCAN -> R.string.mode_scan
        }
    )
    val message: String? = error ?: when {
        !tracking -> stringResource(R.string.hint_moving)
        mode == Mode.SCAN -> when {
            !depthOk -> stringResource(R.string.scan_no_depth)
            recording -> stringResource(R.string.scan_recording)
            scanCount > 0 -> stringResource(R.string.scan_ready)
            else -> stringResource(R.string.scan_start)
        }
        mode == Mode.DISTANCE && points.isEmpty() -> stringResource(R.string.hint_first_point)
        mode == Mode.DISTANCE && points.size == 1 -> stringResource(R.string.hint_second_point)
        mode == Mode.AREA && points.size < 3 -> stringResource(R.string.hint_area_more)
        else -> null
    }
    val big = when {
        mode == Mode.SCAN -> stringResource(R.string.scan_count, scanCount)
        value != null -> if (mode == Mode.DISTANCE) formatLength(value) else formatArea(value)
        else -> "--"
    }
    val small = if (value != null) modeLabel else (message ?: modeLabel)

    val onShare: () -> Unit = {
        scope.launch {
            val uris = withContext(Dispatchers.IO) {
                runCatching { exportScan(context, state.scan) }.getOrNull()
            }
            if (uris == null || uris.isEmpty()) {
                Toast.makeText(context, R.string.error_export, Toast.LENGTH_LONG).show()
            } else {
                val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, null))
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { engine.view }, modifier = Modifier.fillMaxSize())

        // Capa de dibujo: puntos, líneas, área y mira. Recibe los toques de la pantalla.
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { state.tap(it.x, it.y) }
                }
        ) {
            val pts = screen.filterNotNull()

            if (mode == Mode.AREA && pts.size >= 3) {
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                    close()
                }
                drawPath(path, Accent.copy(alpha = 0.25f))
                drawPath(path, Accent, style = Stroke(width = 3.dp.toPx()))
            }

            if (mode == Mode.DISTANCE && pts.size >= 2) {
                drawLine(Color.White, pts[0], pts[1], strokeWidth = 4.dp.toPx())
                val v = value
                if (v != null) {
                    val mid = Offset((pts[0].x + pts[1].x) / 2f, (pts[0].y + pts[1].y) / 2f)
                    val layout = textMeasurer.measure(formatLength(v), labelStyle)
                    val topLeft = Offset(
                        mid.x - layout.size.width / 2f,
                        mid.y - layout.size.height / 2f
                    )
                    drawRoundRect(
                        color = Accent,
                        topLeft = topLeft - Offset(12.dp.toPx(), 6.dp.toPx()),
                        size = Size(
                            layout.size.width + 24.dp.toPx(),
                            layout.size.height + 12.dp.toPx()
                        ),
                        cornerRadius = CornerRadius(12.dp.toPx())
                    )
                    drawText(layout, topLeft = topLeft)
                }
            }

            if (mode != Mode.SCAN) {
                pts.forEach { p ->
                    drawCircle(Color.White, 10.dp.toPx(), p)
                    drawCircle(Accent, 6.dp.toPx(), p)
                }
            }

            // Mira central: turquesa si apunta a una superficie, roja si se está escaneando.
            val ring = when {
                recording -> Recording
                onSurface -> Accent
                else -> Color.White
            }
            drawCircle(ring, 14.dp.toPx(), center, style = Stroke(2.dp.toPx()))
        }

        // Controles: en móvil abajo y arriba; en tableta, un panel lateral.
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth >= 600.dp

            val header: @Composable () -> Unit = {
                ModeChips(mode) { state.setMode(it) }
                ResultCard(big = big, small = small)
            }
            val actions: @Composable () -> Unit = {
                ActionButtons(
                    mode = mode,
                    hasPoints = points.isNotEmpty(),
                    recording = recording,
                    scanCount = scanCount,
                    onUndo = { state.undo() },
                    onAdd = { state.tapCenter() },
                    onClear = { if (mode == Mode.SCAN) state.clearScan() else state.clear() },
                    onToggleRecord = { state.toggleRecording() },
                    onShare = onShare
                )
            }

            if (wide) {
                Column(
                    Modifier
                        .fillMaxHeight()
                        .width(340.dp)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    header()
                    Spacer(Modifier.weight(1f))
                    actions()
                }
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        header()
                    }
                    actions()
                }
            }
        }
    }
}

@Composable
private fun ModeChips(mode: Mode, onChange: (Mode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = mode == Mode.DISTANCE,
            onClick = { onChange(Mode.DISTANCE) },
            label = { Text(stringResource(R.string.mode_distance)) }
        )
        FilterChip(
            selected = mode == Mode.AREA,
            onClick = { onChange(Mode.AREA) },
            label = { Text(stringResource(R.string.mode_area)) }
        )
        FilterChip(
            selected = mode == Mode.SCAN,
            onClick = { onChange(Mode.SCAN) },
            label = { Text(stringResource(R.string.mode_scan)) }
        )
    }
}

@Composable
private fun ResultCard(big: String, small: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.94f)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            Modifier.padding(horizontal = 28.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = big,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = Accent
            )
            Text(
                text = small,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF4A5560)
            )
        }
    }
}

@Composable
private fun ActionButtons(
    mode: Mode,
    hasPoints: Boolean,
    recording: Boolean,
    scanCount: Int,
    onUndo: () -> Unit,
    onAdd: () -> Unit,
    onClear: () -> Unit,
    onToggleRecord: () -> Unit,
    onShare: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (mode == Mode.SCAN) {
            val canUse = scanCount > 0 && !recording
            FilledTonalIconButton(onClick = onShare, enabled = canUse) {
                Icon(Icons.Filled.Share, stringResource(R.string.action_share))
            }
            LargeFloatingActionButton(
                onClick = onToggleRecord,
                containerColor = if (recording) Recording else Accent,
                contentColor = Color.White
            ) {
                if (recording) {
                    Icon(Icons.Filled.Stop, stringResource(R.string.action_stop), Modifier.size(36.dp))
                } else {
                    Icon(
                        Icons.Filled.FiberManualRecord,
                        stringResource(R.string.action_record),
                        Modifier.size(36.dp)
                    )
                }
            }
            FilledTonalIconButton(onClick = onClear, enabled = canUse) {
                Icon(Icons.Filled.Delete, stringResource(R.string.action_clear))
            }
        } else {
            FilledTonalIconButton(onClick = onUndo, enabled = hasPoints) {
                Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.action_undo))
            }
            LargeFloatingActionButton(
                onClick = onAdd,
                containerColor = Accent,
                contentColor = Color.White
            ) {
                Icon(Icons.Filled.Add, stringResource(R.string.action_add), Modifier.size(36.dp))
            }
            FilledTonalIconButton(onClick = onClear, enabled = hasPoints) {
                Icon(Icons.Filled.Delete, stringResource(R.string.action_clear))
            }
        }
    }
}
