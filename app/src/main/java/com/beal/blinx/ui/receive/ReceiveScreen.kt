package com.beal.blinx.ui.receive

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.beal.blinx.protocol.Envelope
import com.beal.blinx.scan.CameraPreview
import com.beal.blinx.ui.common.BlinxTopBar
import com.beal.blinx.ui.common.formatBytes
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

@Composable
fun ReceiveScreen(onBack: () -> Unit, viewModel: ReceiveViewModel = viewModel(factory = ReceiveViewModel.Factory)) {
    val context = LocalContext.current
    val phase by viewModel.phase.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    Scaffold(topBar = { BlinxTopBar("Receive", onBack) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val p = phase) {
                ReceiveViewModel.Phase.Scanning -> CameraGate { Scanner(viewModel) }
                is ReceiveViewModel.Phase.Complete -> Result(p.envelope, viewModel::save, viewModel::reset)
            }
        }
    }
}

/** Shows [content] once the camera permission is granted; otherwise explains and asks. */
@Composable
private fun CameraGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var hasPermission by remember { mutableStateOf(granted()) }
    var asked by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
        asked = true
    }
    LaunchedEffect(Unit) { if (!hasPermission) request.launch(Manifest.permission.CAMERA) }

    if (hasPermission) {
        content()
        return
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("BLInX needs the camera to scan QR codes from the sending device.")
        Button(onClick = { request.launch(Manifest.permission.CAMERA) }) { Text("Grant camera access") }
        if (asked) {
            TextButton(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            }) { Text("Open app settings") }
        }
    }
}

@Composable
private fun Scanner(viewModel: ReceiveViewModel) {
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            CameraPreview(viewModel.analyzer, Modifier.fillMaxSize())
            Text(
                "decode %.0f ms · %.0f scans/s · %.1f QR/s · %.1f new/s · dup %d%%".format(
                    stats.decodeMillis, stats.scansPerSecond, stats.qrPerSecond, stats.newPerSecond, stats.duplicatePercent,
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
            )
        }

        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (progress.total == 0) {
                Text("Point the camera at the sender's QR codes", style = MaterialTheme.typography.titleMedium)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${progress.received} / ${progress.total} frames", style = MaterialTheme.typography.titleMedium)
                    Text("msg ${progress.msgIdHex}", style = MaterialTheme.typography.bodyMedium)
                }
                ChunkGrid(progress.mask, Modifier.fillMaxWidth().height(96.dp))
                OutlinedButton(onClick = viewModel::reset) { Text("Start over") }
            }
        }
    }
}

/** One cell per chunk; filled cells have been received. */
@Composable
private fun ChunkGrid(mask: BooleanArray, modifier: Modifier = Modifier) {
    val received = MaterialTheme.colorScheme.primary
    val missing = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val n = mask.size
        if (n == 0) return@Canvas
        val cols = ceil(sqrt(n * size.width / size.height)).toInt().coerceIn(1, n)
        val rows = ceil(n / cols.toFloat()).toInt()
        val cell = min(size.width / cols, size.height / rows)
        val gap = if (cell >= 6.dp.toPx()) 1.dp.toPx() else 0f
        for (i in 0 until n) {
            drawRect(
                color = if (mask[i]) received else missing,
                topLeft = Offset((i % cols) * cell, (i / cols) * cell),
                size = Size(cell - gap, cell - gap),
            )
        }
    }
}

@Composable
private fun Result(envelope: Envelope, onSave: (Uri) -> Unit, onReset: () -> Unit) {
    val context = LocalContext.current
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(envelope.mimeType)) { uri ->
        if (uri != null) onSave(uri)
    }
    val isText = envelope.kind == Envelope.Kind.TEXT

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (isText) "Text received" else "File received", style = MaterialTheme.typography.headlineSmall)
        Text(
            buildString {
                if (!isText) append(envelope.name).append(" · ")
                append(formatBytes(envelope.content.size.toLong())).append(" · ").append(envelope.mimeType)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (isText) {
            val text = remember(envelope) { envelope.content.decodeToString() }
            OutlinedCard(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                SelectionContainer {
                    Text(text, Modifier.padding(12.dp).verticalScroll(rememberScrollState()))
                }
            }
            Button(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newPlainText("BLInX", text))
            }, modifier = Modifier.fillMaxWidth()) { Text("Copy") }
        } else {
            Button(onClick = { saveLauncher.launch(envelope.name.ifEmpty { "received.bin" }) }, modifier = Modifier.fillMaxWidth()) {
                Text("Save file")
            }
        }
        OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) { Text("Receive another") }
    }
}
