package com.beal.blinx.ui.receive

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.beal.blinx.protocol.Assembler
import com.beal.blinx.protocol.Envelope
import com.beal.blinx.protocol.ProtocolException
import com.beal.blinx.scan.QrFrameAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class ReceiveViewModel(private val app: Application) : ViewModel() {

    sealed interface Phase {
        data object Scanning : Phase
        data class Complete(val envelope: Envelope) : Phase
    }

    data class Progress(
        val msgIdHex: String? = null,
        val received: Int = 0,
        val total: Int = 0,
        /** Snapshot of which chunk indices have arrived, for the progress grid. */
        val mask: BooleanArray = BooleanArray(0),
    )

    /** Rolling scan statistics for the debug overlay, refreshed about once a second. */
    data class Stats(
        val decodeMillis: Float = 0f,
        val scansPerSecond: Float = 0f,
        val qrPerSecond: Float = 0f,
        val newPerSecond: Float = 0f,
        val duplicatePercent: Int = 0,
    )

    private val _phase = MutableStateFlow<Phase>(Phase.Scanning)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    private val _stats = MutableStateFlow(Stats())
    val stats: StateFlow<Stats> = _stats.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    /** One-off user messages (shown as toasts). */
    val messages = _messages.receiveAsFlow()

    // Assembler and counters are touched from the analysis thread and from reset(); guard with a lock.
    private val lock = Any()
    private val assembler = Assembler()
    private var lastOwnFrameAt = 0L
    private val lastToastAt = mutableMapOf<String, Long>()
    private var window = Window(System.currentTimeMillis())
    private var decodeEma = 0f

    val analyzer = QrFrameAnalyzer(::onScan)

    fun reset() = synchronized(lock) {
        assembler.reset()
        lastOwnFrameAt = 0L
        _progress.value = Progress()
        _phase.value = Phase.Scanning
    }

    fun save(uri: Uri) {
        val envelope = (_phase.value as? Phase.Complete)?.envelope ?: return
        viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use { it.write(envelope.content) }
                        ?: throw IOException("could not open destination")
                }
                "Saved"
            } catch (e: IOException) {
                "Save failed: ${e.message}"
            } catch (e: SecurityException) {
                "Save failed: permission denied"
            }
            _messages.trySend(message)
        }
    }

    private fun onScan(payloads: List<ByteArray>, decodeMillis: Long) = synchronized(lock) {
        val now = System.currentTimeMillis()
        decodeEma = if (decodeEma == 0f) decodeMillis.toFloat() else decodeEma * 0.9f + decodeMillis * 0.1f
        window.scans++
        if (_phase.value is Phase.Scanning) payloads.forEach { handle(it, now) }
        if (now - window.start >= 1000) publishStats(now)
    }

    private fun handle(frame: ByteArray, now: Long) {
        window.qrReads++
        when (val result = assembler.accept(frame)) {
            Assembler.Result.NotBlinx -> Unit
            is Assembler.Result.Accepted -> {
                window.newFrames++
                lastOwnFrameAt = now
                publishProgress()
            }
            is Assembler.Result.Duplicate -> {
                window.duplicates++
                lastOwnFrameAt = now
            }
            is Assembler.Result.Complete -> {
                window.newFrames++
                publishProgress()
                _phase.value = Phase.Complete(result.envelope)
            }
            Assembler.Result.OtherMessage -> {
                // The sender moved on (new msgId) and we've seen nothing of the old message for a while: follow it.
                if (now - lastOwnFrameAt > SWITCH_AFTER_MILLIS) {
                    assembler.reset()
                    toast("switch", "Switched to a new message")
                    handle(frame, now)
                }
            }
            is Assembler.Result.Rejected -> {
                toast(result.code, describe(result.code))
                if (result.code == ProtocolException.INTEGRITY) {
                    // All chunks arrived but the message didn't verify; start over and collect again.
                    assembler.reset()
                    _progress.value = Progress()
                }
            }
        }
    }

    private fun publishProgress() {
        val total = assembler.total
        _progress.value = Progress(
            msgIdHex = assembler.msgId?.let { "%08X".format(it) },
            received = assembler.received,
            total = total,
            mask = BooleanArray(total) { assembler.isReceived(it) },
        )
    }

    private fun publishStats(now: Long) {
        val seconds = (now - window.start) / 1000f
        val reads = window.newFrames + window.duplicates
        _stats.value = Stats(
            decodeMillis = decodeEma,
            scansPerSecond = window.scans / seconds,
            qrPerSecond = window.qrReads / seconds,
            newPerSecond = window.newFrames / seconds,
            duplicatePercent = if (reads == 0) 0 else window.duplicates * 100 / reads,
        )
        window = Window(now)
    }

    /** Rate-limited so a sender looping a bad frame doesn't flood the screen. */
    private fun toast(key: String, text: String) {
        val now = System.currentTimeMillis()
        if (now - (lastToastAt[key] ?: 0L) < TOAST_INTERVAL_MILLIS) return
        lastToastAt[key] = now
        _messages.trySend(text)
    }

    private fun describe(code: String): String = when (code) {
        ProtocolException.UNSUPPORTED_VERSION -> "This code was made by a newer BLInX version"
        ProtocolException.UNSUPPORTED_CIPHER -> "Sender uses an encryption method this device can't read"
        ProtocolException.INTEGRITY -> "Message failed its integrity check; collecting again"
        else -> "Received a damaged or inconsistent frame"
    }

    private class Window(val start: Long) {
        var scans = 0
        var qrReads = 0
        var newFrames = 0
        var duplicates = 0
    }

    companion object {
        private const val SWITCH_AFTER_MILLIS = 3_000L
        private const val TOAST_INTERVAL_MILLIS = 3_000L

        val Factory = viewModelFactory {
            initializer { ReceiveViewModel(this[APPLICATION_KEY]!!) }
        }
    }
}
