package com.wangzan101.mika.reflex

import android.speech.tts.TextToSpeech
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates System 1 Vietnamese Reflex matching, < 50ms Android execution, instant Vietnamese voice feedback
 * (using configured TTS with automatic Android system `TextToSpeech` `Locale("vi", "VN")` fallback), and
 * `ConversationStore` turn persistence.
 */
class ReflexCoordinator(private val app: MikaApp) {
    private val executor = AndroidReflexExecutor(app)
    private val utteranceSeq = AtomicLong(0L)
    private val ttsLock = Any()

    @Volatile private var systemTts: TextToSpeech? = null
    @Volatile private var systemTtsReady: Boolean = false
    @Volatile private var pendingUtterance: String? = null

    fun match(userText: String): ReflexIntent? = VietnameseReflexClassifier.classify(userText)

    suspend fun execute(intent: ReflexIntent, speakFeedback: Boolean = true): ReflexOutcome {
        if (intent is ReflexIntent.TaskControl && intent.command != ControlCommand.RESUME) {
            stopFallbackSpeech()
        }
        val outcome = executor.execute(intent)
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
        app.appScope.launch(Dispatchers.Main.immediate) {
            val state = app.voiceSettings.state.value
            if (state.enabled) {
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

    private fun speakWithSystemVietnameseTts(text: String) {
        synchronized(ttsLock) {
            val existing = systemTts
            if (existing != null && systemTtsReady) {
                val id = "vela-reflex-${utteranceSeq.incrementAndGet()}"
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
                            systemTtsReady = true
                            val queued = pendingUtterance
                            pendingUtterance = null
                            if (!queued.isNullOrBlank()) {
                                val id = "vela-reflex-${utteranceSeq.incrementAndGet()}"
                                runCatching { engine.speak(queued, TextToSpeech.QUEUE_FLUSH, null, id) }
                            }
                        } else {
                            pendingUtterance = null
                            runCatching { engine.shutdown() }
                            systemTts = null
                            systemTtsReady = false
                        }
                    }
                }
            }.getOrNull()
        }
    }

    private fun stopFallbackSpeech() {
        synchronized(ttsLock) {
            pendingUtterance = null
            runCatching { systemTts?.stop() }
        }
    }
}
