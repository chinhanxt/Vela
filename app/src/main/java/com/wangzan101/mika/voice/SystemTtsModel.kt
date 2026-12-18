package com.wangzan101.mika.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import com.wangzan101.mika.core.model.TtsCapabilities
import com.wangzan101.mika.core.model.TtsModel
import com.wangzan101.mika.core.model.TtsRequest
import com.wangzan101.mika.core.model.TtsResponse
import com.wangzan101.mika.i18n.AppLanguage
import com.wangzan101.mika.voice.model.VoiceErrorCategory
import com.wangzan101.mika.voice.model.VoiceModelError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * Detects Vietnamese text (both NFC precomposed and NFD combining marks, plus common Vietnamese
 * diacritic words like "Xin chào", "Không", "Vâng") so Android [TextToSpeech] forces `vi-VN`
 * instead of reading Vietnamese words with English phonemes on `en-US` phones/emulators.
 */
object VietnameseTextDetector {
    val VIETNAMESE_LOCALE: Locale = Locale.forLanguageTag("vi-VN")

    private val WORD_REGEX = Regex("\\p{L}+")
    private val UNMISTAKABLE_VI_WORDS = setOf(
        "chào", "vâng", "không", "nhé", "rồi", "giúp",
    )
    private val NON_VI_VOICE_PREFIXES = listOf(
        "en-", "en_", "zh-", "zh_", "ja-", "ja_", "ko-", "ko_",
        "fr-", "fr_", "de-", "de_", "es-", "es_",
    )

    fun isVietnamese(text: String): Boolean {
        if (text.isBlank()) return false
        for (ch in text) {
            if (isUniqueVietnameseChar(ch) || ch == '\u031B' || ch == '\u0309' || ch == '\u0323') {
                return true
            }
        }
        val nfc = Normalizer.normalize(text, Normalizer.Form.NFC)
        for (ch in nfc) {
            if (isUniqueVietnameseChar(ch)) return true
        }
        val lower = nfc.lowercase(Locale.ROOT)
        return WORD_REGEX.findAll(lower).any { it.value in UNMISTAKABLE_VI_WORDS }
    }

    fun resolveLocale(
        text: String,
        appLanguage: AppLanguage,
        defaultLocale: Locale = Locale.getDefault(),
    ): Locale {
        if (appLanguage == AppLanguage.Vietnamese || isVietnamese(text)) {
            return VIETNAMESE_LOCALE
        }
        if (defaultLocale.language.equals("vi", ignoreCase = true)) {
            return VIETNAMESE_LOCALE
        }
        return appLanguage.speechTag?.let(Locale::forLanguageTag) ?: defaultLocale
    }

    internal fun shouldOverrideVoiceForVietnamese(text: String, voiceName: String): Boolean {
        if (voiceName.isEmpty() || !isVietnamese(text)) return false
        return NON_VI_VOICE_PREFIXES.any { voiceName.startsWith(it, ignoreCase = true) }
    }

    private fun isUniqueVietnameseChar(ch: Char): Boolean =
        ch in '\u1EA0'..'\u1EF9' ||
            ch == 'đ' || ch == 'Đ' ||
            ch == 'ă' || ch == 'Ă' ||
            ch == 'ơ' || ch == 'Ơ' ||
            ch == 'ư' || ch == 'Ư'
}

/**
 * 用系统 [TextToSpeech] 合成完整 WAV 的非流式声音模型。有 [keeper] 时引擎留着给下一句用(见 [SystemTtsKeeper]),
 * 否则每次合成新建一个引擎、初始化后合成到临时文件、
 * 等 [SystemTtsEngine.setOnUtteranceProgressListener] 的完成回调再读出字节,完成、出错或取消都一定 stop/shutdown。
 * 交回 [TtsResponse] 后由现有 [VoicePlayer] 播放,不另开播放路径或后台服务。初始化和合成各有上限,
 * 引擎不响应或中途死掉时按超时失败。用哪个引擎由 [engineFactory] 决定(适配器按目录里的 [com.wangzan101.mika.voice.model.TtsBinding.engine] 建)。
 */
class SystemTtsModel(
    private val context: Context,
    private val engineFactory: (Context) -> SystemTtsEngine,
    private val resolvedLanguage: () -> AppLanguage,
    private val outputDir: () -> File,
    private val maxChars: Int = TtsCapabilities().maxChars,
    private val initTimeoutMs: Long = INIT_TIMEOUT_MS,
    private val synthesisTimeoutMs: Long = SYNTHESIS_TIMEOUT_MS,
    /** Keeps the engine ready between sentences; null starts and shuts one down for every sentence. */
    private val keeper: SystemTtsKeeper? = null,
) : TtsModel {
    override val name: String = "system-tts"
    override val capabilities: TtsCapabilities = TtsCapabilities(voices = null, maxChars = maxChars, formats = setOf("wav"))

    override suspend fun synthesize(request: TtsRequest): TtsResponse {
        val kept = keeper ?: return once(request)
        return kept.use(create = { engineFactory(context) }, start = ::start) { engine -> speak(engine, request) }
    }

    /** Starts the kept engine in the background so the first sentence does not wait for it. */
    fun warm() {
        keeper?.warm(create = { engineFactory(context) }, start = ::start)
    }

    private suspend fun once(request: TtsRequest): TtsResponse {
        val engine = engineFactory(context)
        return try {
            start(engine)
            speak(engine, request)
        } finally {
            runCatching { engine.stop() }
            runCatching { engine.shutdown() }
        }
    }

    private suspend fun start(engine: SystemTtsEngine) {
        val ready = CompletableDeferred<Int>()
        engine.init { ready.complete(it) }
        // 引擎没响应(进程起不来、被杀)时不一直等
        val status = withTimeoutOrNull(initTimeoutMs) { ready.await() }
            ?: throw VoiceModelError.Protocol(
                VoiceErrorCategory.TIMEOUT, "System text-to-speech engine did not respond",
            )
        if (status != TextToSpeech.SUCCESS) {
            throw VoiceModelError.Protocol(
                VoiceErrorCategory.SYSTEM_UNAVAILABLE, "System text-to-speech engine is unavailable",
            )
        }
    }

    private suspend fun speak(engine: SystemTtsEngine, request: TtsRequest): TtsResponse {

        // 用户选的音色自带语言,用上了就不再按界面语言挑;这个引擎没有它(换过引擎、旧设置留下的别家音色名、
        // 音色数据被删)时按界面语言用引擎默认的音色
        val voiceName = request.voice?.trim().orEmpty()
        val skipNonViVoice = VietnameseTextDetector.shouldOverrideVoiceForVietnamese(request.text, voiceName)
        val voiceApplied = voiceName.isNotEmpty() && !skipNonViVoice && when (engine.setVoice(voiceName)) {
            SystemVoiceResult.Applied -> true
            SystemVoiceResult.NotOffered -> false
            SystemVoiceResult.Failed -> throw VoiceModelError.Protocol(
                VoiceErrorCategory.SYSTEM_UNAVAILABLE, "System text-to-speech could not use the selected voice",
            )
        }
        if (!voiceApplied) {
            val locale = VietnameseTextDetector.resolveLocale(request.text, resolvedLanguage())
            when (engine.setLanguage(locale)) {
                TextToSpeech.LANG_MISSING_DATA -> throw VoiceModelError.Protocol(
                    VoiceErrorCategory.SYSTEM_UNAVAILABLE, "System text-to-speech language data is missing",
                )
                TextToSpeech.LANG_NOT_SUPPORTED -> throw VoiceModelError.Protocol(
                    VoiceErrorCategory.SYSTEM_UNAVAILABLE, "System text-to-speech does not support this language",
                )
            }
        }
        engine.setSpeechRate(request.speed ?: 1f)

        val dir = outputDir()
        dir.mkdirs()
        val file = File(dir, "mika-tts-${System.nanoTime()}.wav")
        val utteranceId = "mika-tts-${System.nanoTime()}"

        try {
            val complete = CompletableDeferred<Unit>()
            engine.setOnUtteranceProgressListener(
                onDone = { complete.complete(Unit) },
                onError = {
                    complete.completeExceptionally(
                        VoiceModelError.Protocol(
                            VoiceErrorCategory.SYSTEM_UNAVAILABLE, "System text-to-speech synthesis failed",
                        ),
                    )
                },
            )
            if (engine.synthesizeToFile(request.text, file, utteranceId) != TextToSpeech.SUCCESS) {
                throw VoiceModelError.Protocol(
                    VoiceErrorCategory.SYSTEM_UNAVAILABLE, "System text-to-speech synthesis failed",
                )
            }
            // 合成中途引擎死掉时进度回调不会再来
            withTimeoutOrNull(synthesisTimeoutMs) { complete.await() }
                ?: throw VoiceModelError.Protocol(
                    VoiceErrorCategory.TIMEOUT, "System text-to-speech engine stopped responding",
                )

            val bytes = runCatching { file.readBytes() }.getOrDefault(ByteArray(0))
            if (bytes.isEmpty()) {
                throw VoiceModelError.Protocol(
                    VoiceErrorCategory.PROTOCOL_ERROR, "System text-to-speech produced no audio",
                )
            }
            return TtsResponse(bytes, "audio/wav")
        } finally {
            runCatching { file.delete() }
        }
    }

    companion object {
        const val INIT_TIMEOUT_MS = 10_000L
        const val SYNTHESIS_TIMEOUT_MS = 60_000L
    }
}

/**
 * One ready system speech engine kept between sentences and replies. Binding and warming a fresh engine took about
 * 0.4 s on a Galaxy A17, a warm one gives its first sound in under 0.1 s. Sentences take turns on it; an engine that
 * failed or timed out is let go at once, and one left unused for [idleMs] is shut down.
 */
class SystemTtsKeeper(
    private val idleMs: Long = IDLE_MS,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val lock = Mutex()
    private var kept: SystemTtsEngine? = null
    private var closer: Job? = null

    suspend fun <T> use(
        create: () -> SystemTtsEngine,
        start: suspend (SystemTtsEngine) -> Unit,
        work: suspend (SystemTtsEngine) -> T,
    ): T = lock.withLock {
        closer?.cancel()
        val warm = kept
        kept = null
        val engine = warm ?: create()
        try {
            if (warm == null) start(engine)
            val out = work(engine)
            keep(engine)
            out
        } catch (e: Throwable) {
            runCatching { engine.stop() }
            runCatching { engine.shutdown() }
            throw e
        }
    }

    /** Gets an engine ready in the background when none is kept; does nothing while one is or a sentence is speaking. */
    fun warm(create: () -> SystemTtsEngine, start: suspend (SystemTtsEngine) -> Unit) {
        if (kept != null || lock.isLocked) return
        scope.launch {
            lock.withLock {
                if (kept != null) return@withLock
                val engine = runCatching { create() }.getOrNull() ?: return@withLock
                try {
                    start(engine)
                    keep(engine)
                } catch (e: Throwable) {
                    runCatching { engine.shutdown() }
                    if (e is kotlinx.coroutines.CancellationException) throw e
                }
            }
        }
    }

    /** Call under [lock]. */
    private fun keep(engine: SystemTtsEngine) {
        kept = engine
        closer?.cancel()
        closer = scope.launch {
            delay(idleMs)
            lock.withLock {
                if (kept === engine) {
                    kept = null
                    runCatching { engine.shutdown() }
                }
            }
        }
    }

    companion object {
        const val IDLE_MS = 180_000L
    }
}
