package com.beal.blinx.ui.send

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.beal.blinx.settings.BlinxSettings
import com.beal.blinx.ui.common.BlinxTopBar
import com.beal.blinx.ui.send.SendViewModel.UiState

@Composable
fun SendScreen(onBack: () -> Unit, viewModel: SendViewModel = viewModel(factory = SendViewModel.Factory)) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sending = state as? UiState.Sending

    // While sending, back returns to the composer instead of leaving the screen.
    BackHandler(enabled = sending != null) { viewModel.stop() }

    Scaffold(
        topBar = { BlinxTopBar(if (sending != null) "Sending" else "Send", onBack = { if (sending != null) viewModel.stop() else onBack() }) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                is UiState.Editing -> Composer(s.error, settings, viewModel::sendText, viewModel::sendFile)
                UiState.Preparing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is UiState.Sending -> {
                    SendingWindowEffects(secure = settings?.secureDisplay ?: true)
                    Player(s.message, viewModel)
                }
            }
        }
    }
}

@Composable
private fun Composer(
    error: String?,
    settings: BlinxSettings?,
    onSendText: (String) -> Unit,
    onSendFile: (android.net.Uri) -> Unit,
) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var text by rememberSaveable { mutableStateOf("") }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onSendFile(uri)
    }

    Column(
        Modifier.fillMaxSize().imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("Text", "File").forEachIndexed { i, label ->
                SegmentedButton(
                    selected = mode == i,
                    onClick = { mode = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                ) { Text(label) }
            }
        }

        if (mode == 0) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Message") },
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                minLines = 6,
            )
            Button(onClick = { onSendText(text) }, enabled = text.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("Generate QR codes")
            }
        } else {
            Button(onClick = { pickFile.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text("Choose file")
            }
        }

        if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }

        settings?.let {
            Text(
                "ECC ${it.errorCorrection} · ${it.chunkSizeBytes} B chunks · ${it.framesPerSecond} fps",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Player(message: SendViewModel.MessageInfo, viewModel: SendViewModel) {
    val player by viewModel.player.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            player.image?.let {
                Image(
                    bitmap = it,
                    contentDescription = "QR frame ${player.index + 1} of ${player.total}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                )
            }
        }

        LinearProgressIndicator(
            progress = { if (player.total == 0) 0f else (player.index + 1f) / player.total },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Frame ${player.index + 1} / ${player.total}", style = MaterialTheme.typography.titleMedium)
        Text(
            "${message.label} · ${message.sizeLabel} · msg ${message.msgIdHex}\n" +
                "ECC ${message.ecc} · ${message.chunkSize} B chunks",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { viewModel.changeFps(-1) }) { Text("−") }
            Text("${player.fps} fps", Modifier.width(56.dp), style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = { viewModel.changeFps(1) }) { Text("+") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { viewModel.step(-1) }, enabled = player.paused) { Text("‹") }
            FilledTonalButton(onClick = viewModel::togglePause) { Text(if (player.paused) "Play" else "Pause") }
            OutlinedButton(onClick = { viewModel.step(1) }, enabled = player.paused) { Text("›") }
        }
    }
}

/** Keeps the screen on at full brightness while sending and optionally blocks screenshots. */
@Composable
private fun SendingWindowEffects(secure: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, secure) {
        val flags = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            (if (secure) WindowManager.LayoutParams.FLAG_SECURE else 0)
        val previousBrightness = window.attributes.screenBrightness
        window.addFlags(flags)
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        onDispose {
            window.clearFlags(flags)
            window.attributes = window.attributes.apply { screenBrightness = previousBrightness }
        }
    }
}
