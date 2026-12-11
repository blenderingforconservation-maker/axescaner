package com.ponteabrillar.medidor

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk

/** Color principal de la app (turquesa oscuro, tono calmado sobre la cámara). */
val Accent = Color(0xFF0A7E8C)

class MainActivity : ComponentActivity() {

    private lateinit var state: MeasureState
    private lateinit var engine: ArEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        // Primero: registrar fallos y leer el del último intento, antes de cualquier otra cosa.
        CrashLog.install(this)
        val lastCrash = listOfNotNull(CrashLog.readAndClear(this), CrashLog.previousRunTrace(this))
            .joinToString("\n\n")
            .ifEmpty { null }
        CrashLog.trace(this, "onCreate")

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        state = MeasureState()
        engine = ArEngine(this, state)
        CrashLog.trace(this, "engine")
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Accent)) {
                App(state, engine, lastCrash)
            }
        }
    }

    override fun onDestroy() {
        engine.destroy()
        super.onDestroy()
    }
}

@Composable
private fun App(state: MeasureState, engine: ArEngine, lastCrash: String?) {
    val context = LocalContext.current

    var crashText by remember { mutableStateOf(lastCrash) }
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasCamera = it
    }
    val arSupported = remember {
        runCatching { ArCoreApk.getInstance().checkAvailability(context) }
            .getOrDefault(ArCoreApk.Availability.UNKNOWN_CHECKING) !=
            ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE
    }

    val crash = crashText
    Surface(Modifier.fillMaxSize()) {
        when {
            crash != null -> CrashScreen(crash) { crashText = null }

            !arSupported -> InfoScreen(
                title = stringResource(R.string.unsupported_title),
                body = stringResource(R.string.unsupported_body),
                buttonText = null,
                onButton = {}
            )

            !hasCamera -> InfoScreen(
                title = stringResource(R.string.permission_title),
                body = stringResource(R.string.permission_body),
                buttonText = stringResource(R.string.permission_button),
                onButton = { askCamera.launch(Manifest.permission.CAMERA) }
            )

            else -> MeasureScreen(state, engine)
        }
    }
}

@Composable
private fun CrashScreen(text: String, onContinue: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(20.dp)
    ) {
        Text(
            text = stringResource(R.string.crash_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.crash_continue))
        }
    }
}

@Composable
private fun InfoScreen(title: String, body: String, buttonText: String?, onButton: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Filled.CameraAlt,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = Accent
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center
        )
        if (buttonText != null) {
            Spacer(Modifier.height(24.dp))
            Button(onClick = onButton) {
                Text(buttonText)
            }
        }
    }
}
