package com.beal.blinx.ui.send

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.beal.blinx.BlinxApplication
import com.beal.blinx.protocol.Envelope
import com.beal.blinx.protocol.FrameHeader
import com.beal.blinx.protocol.MessageEncoder
import com.beal.blinx.qr.QrEncoder
import com.beal.blinx.qr.toBitmap
import com.beal.blinx.settings.BlinxSettings
import com.beal.blinx.settings.QrErrorCorrection
import com.beal.blinx.settings.SettingsRepository
import com.beal.blinx.ui.common.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class SendViewModel(
    private val app: Application,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    sealed interface UiState {
        data class Editing(val error: String? = null) : UiState
        data object Preparing : UiState
        data class Sending(val message: MessageInfo) : UiState
    }

    data class MessageInfo(
        val label: String,
        val sizeLabel: String,
        val msgIdHex: String,
        val totalFrames: Int,
        val chunkSize: Int,
        val ecc: QrErrorCorrection,
    )

    data class PlayerState(
        val image: ImageBitmap? = null,
        val index: Int = 0,
        val total: Int = 0,
        val fps: Int = 1,
        val paused: Boolean = false,
    )

    val settings: StateFlow<BlinxSettings?> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _uiState = MutableStateFlow<UiState>(UiState.Editing())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _player = MutableStateFlow(PlayerState())
    val player: StateFlow<PlayerState> = _player.asStateFlow()

    /** Frames live only in memory for the duration of a send; nothing is written to disk. */
    private var frames: List<ByteArray> = emptyList()
    private var ecc = QrErrorCorrection.M
    private var cache: Array<ImageBitmap?> = emptyArray()
    private var loopJob: Job? = null

    fun sendText(text: String) {
        if (text.isEmpty()) return
        prepare { Envelope.text(text) to "Text (${text.length} chars)" }
    }

    fun sendFile(uri: Uri) = prepare { settings ->
        val resolver = app.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "file"
        val mime = resolver.getType(uri)?.takeIf { it.length <= Envelope.MAX_STRING_BYTES }
            ?: "application/octet-stream"
        val limit = settings.maxFileSizeBytes
        val bytes = resolver.openInputStream(uri)?.use { it.readAtMost(limit + 1) }
            ?: throw IOException("Could not open file")
        if (bytes.size > limit) {
            throw UserError("File is larger than the ${formatBytes(limit)} limit (see Settings)")
        }
        Envelope(Envelope.Kind.FILE, truncateUtf8(name, Envelope.MAX_STRING_BYTES), mime, bytes) to name
    }

    fun stop() {
        loopJob?.cancel()
        frames = emptyList()
        cache = emptyArray()
        _player.value = PlayerState()
        _uiState.value = UiState.Editing()
    }

    fun togglePause() {
        if (frames.isEmpty()) return
        if (_player.value.paused) {
            _player.update { it.copy(paused = false) }
            startLoop()
        } else {
            loopJob?.cancel()
            _player.update { it.copy(paused = true) }
        }
    }

    /** Step one frame while paused. */
    fun step(delta: Int) {
        if (frames.isEmpty() || !_player.value.paused) return
        val index = Math.floorMod(_player.value.index + delta, frames.size)
        viewModelScope.launch(Dispatchers.Default) {
            val image = render(index)
            _player.update { it.copy(image = image, index = index) }
        }
    }

    /** Adjust the rate for this session only; the saved default lives in Settings. */
    fun changeFps(delta: Int) {
        _player.update { it.copy(fps = (it.fps + delta).coerceIn(BlinxSettings.FPS_RANGE)) }
    }

    private fun prepare(load: suspend (BlinxSettings) -> Pair<Envelope, String>) {
        if (_uiState.value is UiState.Preparing) return
        _uiState.value = UiState.Preparing
        viewModelScope.launch {
            try {
                val settings = settings.value ?: settings.first { it != null }!!
                val (envelope, label) = withContext(Dispatchers.IO) { load(settings) }
                val msgId = MessageEncoder.newMsgId()
                val encoded = withContext(Dispatchers.Default) {
                    val plaintextSize = envelope.encode().size
                    if (plaintextSize > settings.maxFileSizeBytes + 512) {
                        throw UserError("Message is larger than the size limit (see Settings)")
                    }
                    try {
                        MessageEncoder.encode(envelope, settings.chunkSizeBytes, msgId)
                    } catch (e: IllegalArgumentException) {
                        throw UserError("Too many frames needed (max ${FrameHeader.MAX_FRAMES}); increase the chunk size")
                    }
                }
                frames = encoded
                ecc = settings.errorCorrection
                cache = arrayOfNulls(if (encoded.size <= CACHE_ALL_FRAMES) encoded.size else 0)
                _player.value = PlayerState(total = encoded.size, fps = settings.framesPerSecond)
                _uiState.value = UiState.Sending(
                    MessageInfo(
                        label = label,
                        sizeLabel = formatBytes(envelope.content.size.toLong()),
                        msgIdHex = "%08X".format(msgId),
                        totalFrames = encoded.size,
                        chunkSize = settings.chunkSizeBytes,
                        ecc = settings.errorCorrection,
                    ),
                )
                startLoop()
            } catch (e: UserError) {
                _uiState.value = UiState.Editing(e.message)
            } catch (e: IOException) {
                _uiState.value = UiState.Editing("Could not read file: ${e.message}")
            } catch (e: SecurityException) {
                _uiState.value = UiState.Editing("Permission denied reading file")
            }
        }
    }

    /**
     * Shows frames on an absolute schedule (start + n * interval) so timing doesn't drift, and renders
     * the next frame while the current one is on screen.
     */
    private fun startLoop() {
        loopJob?.cancel()
        loopJob = viewModelScope.launch(Dispatchers.Default) {
            var index = _player.value.index
            var image = render(index)
            var deadline = System.nanoTime()
            while (isActive) {
                _player.update { it.copy(image = image, index = index) }
                deadline += 1_000_000_000L / _player.value.fps
                index = (index + 1) % frames.size
                image = render(index)
                val waitNanos = deadline - System.nanoTime()
                if (waitNanos > 0) delay(waitNanos / 1_000_000) else deadline = System.nanoTime()
            }
        }
    }

    private fun render(index: Int): ImageBitmap =
        cache.getOrNull(index) ?: QrEncoder.encode(frames[index], ecc).toBitmap().asImageBitmap()
            .also { if (index < cache.size) cache[index] = it }

    override fun onCleared() {
        loopJob?.cancel()
    }

    private class UserError(message: String) : Exception(message)

    companion object {
        /** Small messages are cached entirely; larger ones are rendered on the fly. */
        private const val CACHE_ALL_FRAMES = 64

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as BlinxApplication
                SendViewModel(app, app.settingsRepository)
            }
        }

        /** Reads up to [max] bytes, so oversized files are rejected without loading them whole. */
        private fun java.io.InputStream.readAtMost(max: Long): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var remaining = max
            while (remaining > 0) {
                val n = read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                remaining -= n
            }
            return out.toByteArray()
        }

        /** Truncate to [maxBytes] of UTF-8, keeping a short extension when possible. */
        internal fun truncateUtf8(name: String, maxBytes: Int): String {
            if (name.encodeToByteArray().size <= maxBytes) return name
            val dot = name.lastIndexOf('.')
            val ext = if (dot > 0 && name.length - dot <= 16) name.substring(dot) else ""
            var stem = name.substring(0, name.length - ext.length)
            while ((stem + ext).encodeToByteArray().size > maxBytes) {
                stem = stem.substring(0, stem.offsetByCodePoints(stem.length, -1))
            }
            return stem + ext
        }
    }
}
