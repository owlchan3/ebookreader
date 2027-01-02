package com.ebookreader.ui.decompose

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.ebookreader.di.Injector
import com.ebookreader.domain.model.DialogueTurn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 焦点讨论语音朗读器（复用用户已配置的云端或系统 TTS）。
 */
class DialogueAudioPlayer(context: Context) {

    private val appContext = context.applicationContext
    private val apiKeyManager = Injector.apiKeyManager()
    private val cloudTts = Injector.cloudTtsClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _activeIndex = MutableStateFlow(-1)
    val activeIndex: StateFlow<Int> = _activeIndex.asStateFlow()

    private val _preparing = MutableStateFlow(false)
    val preparing: StateFlow<Boolean> = _preparing.asStateFlow()

    private var job: Job? = null
    private var player: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false

    fun toggle(turns: List<DialogueTurn>, fromIndex: Int = 0) {
        if (turns.isEmpty()) return
        if (_activeIndex.value >= 0 || job?.isActive == true) {
            stop()
        } else {
            startFrom(turns, fromIndex.coerceIn(0, turns.lastIndex))
        }
    }

    fun playTurn(turns: List<DialogueTurn>, index: Int) {
        if (turns.isEmpty()) return
        stopEngines()
        startFrom(turns, index.coerceIn(0, turns.lastIndex))
    }

    private fun startFrom(turns: List<DialogueTurn>, start: Int) {
        job?.cancel()
        job = scope.launch {
            try {
                for (i in start until turns.size) {
                    _activeIndex.value = i
                    val turn = turns[i]
                    val text = EditorialMarkdownParser.stripForSpeech(turn.text)
                    if (text.isBlank()) continue

                    val usedCloud = if (
                        apiKeyManager.getTtsProvider() == "openai" &&
                        apiKeyManager.getTtsOpenAiKey().isNotBlank() &&
                        apiKeyManager.getTtsOpenAiUrl().isNotBlank()
                    ) {
                        speakCloud("${turn.speaker}：$text")
                    } else false

                    if (!usedCloud) {
                        speakSystem(text, isSecondVoice = turn.role == "b")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                _preparing.value = false
                _activeIndex.value = -1
            }
        }
    }

    private suspend fun speakCloud(text: String): Boolean {
        return try {
            _preparing.value = true
            val wav = withContext(Dispatchers.IO) { cloudTts.synthesize(text) }
            _preparing.value = false
            val file = withContext(Dispatchers.IO) {
                File(appContext.cacheDir, "analysis_dialogue.wav").apply { writeBytes(wav) }
            }
            suspendCancellableCoroutine { cont ->
                releaseMediaPlayer()
                val mp = MediaPlayer()
                player = mp
                cont.invokeOnCancellation { releaseMediaPlayer() }
                try {
                    mp.setDataSource(file.absolutePath)
                    mp.setOnCompletionListener {
                        releaseMediaPlayer()
                        if (cont.isActive) cont.resume(true)
                    }
                    mp.setOnErrorListener { _, _, _ ->
                        releaseMediaPlayer()
                        if (cont.isActive) cont.resume(false)
                        true
                    }
                    mp.prepare()
                    mp.start()
                } catch (_: Exception) {
                    releaseMediaPlayer()
                    if (cont.isActive) cont.resume(false)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _preparing.value = false
            false
        }
    }

    private suspend fun getSystemTts(): TextToSpeech? {
        val cur = tts
        if (cur != null && ttsReady) return cur
        return suspendCancellableCoroutine { cont ->
            var ref: TextToSpeech? = null
            val pkg = apiKeyManager.getTtsEngine().takeIf { it.isNotBlank() }
            val cb = TextToSpeech.OnInitListener { status ->
                val inst = ref
                if (status == TextToSpeech.SUCCESS && inst != null) {
                    runCatching { inst.language = Locale.SIMPLIFIED_CHINESE }
                    ttsReady = true
                    tts = inst
                    if (cont.isActive) cont.resume(inst)
                } else if (cont.isActive) {
                    cont.resume(null)
                }
            }
            ref = if (pkg != null) TextToSpeech(appContext, cb, pkg) else TextToSpeech(appContext, cb)
        }
    }

    private suspend fun speakSystem(text: String, isSecondVoice: Boolean) {
        val engine = getSystemTts() ?: return
        val speed = apiKeyManager.getTtsSpeed().coerceIn(0.6f, 2.0f)
        engine.setSpeechRate(if (isSecondVoice) (speed * 1.03f).coerceAtMost(2.0f) else speed)
        engine.setPitch(if (isSecondVoice) 0.89f else 1.02f)

        val id = "dlg_${System.nanoTime()}"
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { engine.stop() } }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == id && cont.isActive) cont.resume(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == id && cont.isActive) cont.resume(Unit)
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == id && cont.isActive) cont.resume(Unit)
                }
            })
            if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS && cont.isActive) {
                cont.resume(Unit)
            }
        }
    }

    private fun releaseMediaPlayer() {
        val mp = player ?: return
        player = null
        runCatching { if (mp.isPlaying) mp.stop() }
        runCatching { mp.release() }
    }

    private fun stopEngines() {
        job?.cancel()
        job = null
        _preparing.value = false
        releaseMediaPlayer()
        runCatching { tts?.stop() }
    }

    fun stop() {
        stopEngines()
        _activeIndex.value = -1
    }

    fun release() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        ttsReady = false
        scope.cancel()
    }
}

@Composable
fun rememberDialogueAudioPlayer(): DialogueAudioPlayer {
    val ctx = LocalContext.current
    val player = remember { DialogueAudioPlayer(ctx) }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    return player
}
