package com.wangzan101.mika.reflex

import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.chat.CurrentChat
import com.wangzan101.mika.core.agent.DeskTurn
import com.wangzan101.mika.core.agent.Turn
import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.ReflexIntent.ControlCommand
import com.wangzan101.mika.core.reflex.ReflexOutcome
import com.wangzan101.mika.core.reflex.VietnameseReflexClassifier
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import com.wangzan101.mika.voice.VN_TTS_REF
import com.wangzan101.mika.voice.VnVoiceHostProber
import com.wangzan101.mika.voice.VoicePlayback
import com.wangzan101.mika.voice.model.TtsSelectionController
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates System 1 Vietnamese Reflex matching, < 50ms Android execution, instant Vietnamese voice feedback
 * (using configured TTS with automatic Android system `TextToSpeech` `Locale("vi", "VN")` fallback), and
 * `ConversationStore` turn persistence.
 */
class ReflexCoordinator(private val app: MikaApp) {
    private companion object {
        const val TELL_STARTS_MS = 12_000L
        const val TELL_LETTER_MS = 160L
    }

    private val executor = AndroidReflexExecutor(app)
    private val utteranceSeq = AtomicLong(0L)
    private val ttsLock = Any()

    @Volatile private var systemTts: TextToSpeech? = null
    @Volatile private var systemTtsReady: Boolean = false
    @Volatile private var pendingUtterance: String? = null

    private val _systemSpeaking = MutableStateFlow(false)

    /** The phone's own voice is talking right now (the configured voice reports through the voice player instead). */
    val systemSpeaking: StateFlow<Boolean> = _systemSpeaking.asStateFlow()

    /** When something was last handed over to be spoken ([SystemClock.uptimeMillis]). */
    @Volatile var lastSpokeAt: Long = 0L
        private set

    /** Reads [text] aloud, replacing whatever is being said: the chosen voice when there is one, else the phone's own. */
    fun say(text: String) {
        if (text.isNotBlank()) speakAsync(text)
    }

    /** Says [text] and returns when it has been said or was cut short. */
    suspend fun tell(text: String) {
        if (text.isBlank()) return
        lastSpokeAt = SystemClock.uptimeMillis()
        val most = TELL_STARTS_MS + text.length * TELL_LETTER_MS
        withContext(Dispatchers.Main.immediate) {
            if (app.voiceSettings.state.value.enabled && app.hasVoice() && !phoneVoiceIsMeant()) {
                stopFallbackSpeech()
                val state = app.voicePlayer.state
                val spoke = try {
                    withTimeoutOrNull(most) {
                        app.speak(text)
                        state.first { it !is VoicePlayback.Playing && it !is VoicePlayback.Loading }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (spoke != null && spoke !is VoicePlayback.Error) return@withContext
            }
            val end = CompletableDeferred<Unit>()
            synchronized(ttsLock) { waiting?.complete(Unit); waiting = end }
            speakWithSystemVietnameseTts(text)
            withTimeoutOrNull(most) { end.await() }
        }
        lastSpokeAt = SystemClock.uptimeMillis()
    }

    @Volatile private var waiting: CompletableDeferred<Unit>? = null

    fun stopSpeaking() {
        app.stopVoicePlayback()
        stopFallbackSpeech()
    }

    /** When a reflex last did what was asked ([SystemClock.uptimeMillis]); Vela's turn clock reads it. */
    @Volatile var handledAt: Long = 0L
        private set

    /** The quick command in [userText], or in another way the recogniser heard it ([HeardAlternates]). */
    fun match(userText: String): ReflexIntent? {
        VietnameseReflexClassifier.classify(userText)?.let { found ->
            // a sum while the calculator is open is also shown on it
            if (found is ReflexIntent.DirectAnswer && found.category == "math") com.wangzan101.mika.core.reflex.EverydaySums.keysFor(userText)?.let { return it }
            return found
        }
        for (other in com.wangzan101.mika.voice.HeardAlternates.variants(userText)) {
            val intent = VietnameseReflexClassifier.classify(other) ?: continue
            android.util.Log.i("VelaHear", "understood from the recogniser's other guess")
            return intent
        }
        return null
    }

    suspend fun execute(intent: ReflexIntent, speakFeedback: Boolean = true): ReflexOutcome {
        val voiceWasSpeaking = _systemSpeaking.value
        if (intent is ReflexIntent.TaskControl && intent.command != ControlCommand.RESUME) {
            stopFallbackSpeech()
        }
        val outcome = executor.execute(intent, voiceWasSpeaking)
        if (outcome is ReflexOutcome.Handled) handledAt = SystemClock.uptimeMillis()
        if (speakFeedback && outcome is ReflexOutcome.Handled && outcome.spokenReply.isNotBlank()) {
            speakAsync(outcome.spokenReply)
        }
        return outcome
    }

    suspend fun recordInConversation(
        conversationId: String,
        userText: String,
        outcome: ReflexOutcome.Handled,
        runId: String = DeskTurn.RUN_PREFIX + UUID.randomUUID(),
        atMs: Long = System.currentTimeMillis(),
    ): Turn = withContext(Dispatchers.IO) {
        val store = app.conversations
        val resolvedId = conversationId.trim().ifEmpty {
            (store.currentChat() as? CurrentChat.Open)?.id ?: store.newConversation()
        }
        if (conversationId.isBlank()) {
            store.setCurrent(CurrentChat.Open(resolvedId))
        }
        val turn = Turn(
            userText = userText,
            outcome = outcome.displayReply,
            status = DeskTurn.STATUS,
            runId = runId,
            atMs = atMs,
        )
        store.append(resolvedId, turn)
        turn
    }

    private fun speakAsync(spokenText: String) {
        lastSpokeAt = SystemClock.uptimeMillis()
        app.appScope.launch(Dispatchers.Main.immediate) {
            val state = app.voiceSettings.state.value
            // without a chosen voice app.speak returns silently, which is not the same as having spoken
            if (state.enabled && app.hasVoice() && !phoneVoiceIsMeant()) {
                stopFallbackSpeech()
                val primarySpoke = try {
                    app.speak(spokenText)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (primarySpoke) return@launch
            }
            speakWithSystemVietnameseTts(spokenText)
        }
    }

    /**
     * The chosen voice would end up at the phone's own one. The copy kept ready here starts at once, where going through the
     * model chain connects to the speech engine again for every sentence (more than half a second each time).
     */
    private fun phoneVoiceIsMeant(): Boolean {
        val models = VoiceModelEnvironment.get(app)
        if (!models.tts.migrated || models.tts.systemEngine().isNotBlank()) return false
        val chosen = models.tts.current() ?: return false
        if (chosen == TtsSelectionController.SYSTEM_TTS_REF) return app.voiceSettings.state.value.voice.isBlank()
        if (chosen != VN_TTS_REF || models.tts.backupsFor(chosen).firstOrNull() != TtsSelectionController.SYSTEM_TTS_REF) return false
        val server = runCatching { models.tts.requireModel(chosen).model.tts?.endpoint }.getOrNull() ?: return false
        return !VnVoiceHostProber.isEndpointReachable(server)
    }

    private fun speakWithSystemVietnameseTts(text: String) {
        synchronized(ttsLock) {
            val existing = systemTts
            if (existing != null && systemTtsReady) {
                val id = "vela-reflex-${utteranceSeq.incrementAndGet()}"
                runCatching { existing.setSpeechRate(app.voiceSettings.state.value.speed) }
                runCatching { existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) }
                return
            }
            pendingUtterance = text
            if (existing != null) return
            systemTts = runCatching {
                TextToSpeech(app.applicationContext) { status ->
                    synchronized(ttsLock) {
                        val engine = systemTts ?: return@TextToSpeech
                        if (status == TextToSpeech.SUCCESS) {
                            val viLocale = Locale.forLanguageTag("vi-VN")
                            val langRes = engine.setLanguage(viLocale)
                            if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                                runCatching { engine.setLanguage(Locale.getDefault()) }
                            }
                            engine.setOnUtteranceProgressListener(progress)
                            systemTtsReady = true
                            val queued = pendingUtterance
                            pendingUtterance = null
                            if (!queued.isNullOrBlank()) {
                                val id = "vela-reflex-${utteranceSeq.incrementAndGet()}"
                                runCatching { engine.speak(queued, TextToSpeech.QUEUE_FLUSH, null, id) }
                            }
                        } else {
                            pendingUtterance = null
                            waiting?.complete(Unit)
                            runCatching { engine.shutdown() }
                            systemTts = null
                            systemTtsReady = false
                        }
                    }
                }
            }.getOrNull()
        }
    }

    /** Only the newest utterance counts: a flushed one may report its end after the next one has begun. */
    private val progress = object : UtteranceProgressListener() {
        private fun ended(id: String?) {
            if (id == "vela-reflex-${utteranceSeq.get()}") {
                _systemSpeaking.value = false
                waiting?.complete(Unit)
            }
        }
        override fun onStart(id: String?) { _systemSpeaking.value = true }
        override fun onDone(id: String?) = ended(id)
        override fun onStop(id: String?, interrupted: Boolean) = ended(id)
        @Deprecated("Deprecated in Java")
        override fun onError(id: String?) = ended(id)
    }

    private fun stopFallbackSpeech() {
        synchronized(ttsLock) {
            pendingUtterance = null
            runCatching { systemTts?.stop() }
            waiting?.complete(Unit)
            _systemSpeaking.value = false
        }
    }
}
