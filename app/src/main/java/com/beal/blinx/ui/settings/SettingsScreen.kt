package com.beal.blinx.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.beal.blinx.settings.BlinxSettings
import com.beal.blinx.settings.QrErrorCorrection
import com.beal.blinx.ui.common.BlinxTopBar
import com.beal.blinx.ui.common.formatBytes
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    Scaffold(topBar = { BlinxTopBar("Settings", onBack) }) { padding ->
        val current = settings ?: return@Scaffold
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsContent(current, viewModel::update)
        }
    }
}

@Composable
private fun SettingsContent(settings: BlinxSettings, update: ((BlinxSettings) -> BlinxSettings) -> Unit) {
    SectionHeader("QR codes")

    Text("Error correction", style = MaterialTheme.typography.bodyLarge)
    ChoiceRow(
        options = QrErrorCorrection.entries,
        selected = settings.errorCorrection,
        label = { it.name },
        onSelect = { ecc -> update { it.copy(errorCorrection = ecc) } },
    )

    val maxChunk = BlinxSettings.maxChunkBytes(settings.errorCorrection)
    SteppedSlider(
        label = { "Chunk size: $it bytes" },
        value = settings.chunkSizeBytes,
        range = BlinxSettings.MIN_CHUNK_BYTES..maxChunk,
        step = BlinxSettings.CHUNK_STEP_BYTES,
        onCommit = { size -> update { it.copy(chunkSizeBytes = size) } },
    )

    HorizontalDivider()
    SectionHeader("Playback")

    SteppedSlider(
        label = { "Frame rate: $it fps" },
        value = settings.framesPerSecond,
        range = BlinxSettings.FPS_RANGE,
        step = 1,
        onCommit = { fps -> update { it.copy(framesPerSecond = fps) } },
    )

    HorizontalDivider()
    SectionHeader("Transfer")

    Text("Max file size", style = MaterialTheme.typography.bodyLarge)
    ChoiceRow(
        options = BlinxSettings.MAX_FILE_SIZE_OPTIONS,
        selected = settings.maxFileSizeBytes,
        label = { formatBytes(it) },
        onSelect = { size -> update { it.copy(maxFileSizeBytes = size) } },
    )

    HorizontalDivider()
    SectionHeader("Privacy")

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Block screenshots while sending", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Prevents screenshots and screen recordings of the QR codes",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = settings.secureDisplay,
            onCheckedChange = { secure -> update { it.copy(secureDisplay = secure) } },
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun <T> ChoiceRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(label(option)) }
        }
    }
}

/** Slider that snaps to [step] and only persists when the drag ends. */
@Composable
private fun SteppedSlider(
    label: (Int) -> String,
    value: Int,
    range: IntRange,
    step: Int,
    onCommit: (Int) -> Unit,
) {
    val state = remember(value, range, step) {
        SliderState(
            value.toFloat(),
            ((range.last - range.first) / step - 1).coerceAtLeast(0),
            range.first.toFloat()..range.last.toFloat(),
        )
    }
    fun snapped() = (range.first + ((state.value - range.first) / step).roundToInt() * step).coerceIn(range)

    Column {
        Text(label(snapped()), style = MaterialTheme.typography.bodyLarge)
        Slider(
            state = state,
            onValueChange = { state.value = it },
            onValueChangeFinished = { onCommit(snapped()) },
        )
    }
}
