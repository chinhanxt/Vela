package com.wangzan101.mika.voice

import android.content.Context
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.core.model.TtsRequest
import com.wangzan101.mika.settings.VoiceSettings
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import com.wangzan101.mika.voice.model.settingsProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Strips Markdown formatting and eagerly splits the opening clause/sentence at `<= 68` characters
 * so VieNeu begins streaming 48 kHz PCM audio with minimal TTFA (~41-115 ms), while subsequent
 * sentences (`<= 220` chars) are prefetched in parallel by [VoicePlayer].
 */
object FastSpeechChunker {
    const val FIRST_CHUNK_MAX_CHARS = 68
    const val NEXT_CHUNK_MAX_CHARS = 220
    private const val MIN_CLAUSE_CUT_CHARS = 10
    private const val MIN_SUBSEQUENT_SENTENCE_CHARS = 28

    private val GRAPHEME = Regex("\\X")
    private val FENCED_CODE_BLOCK = Regex("```[\\s\\S]*?```")
    private val FENCED_CODE_UNCLOSED = Regex("```[\\s\\S]*$")
    private val IMAGE_LINK = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val MARKDOWN_LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val BARE_URL = Regex("https?://\\S+")
    private val ATX_HEADING = Regex("(?m)^\\s*#{1,6}\\s+")
    private val BLOCKQUOTE = Regex("(?m)^\\s*>+\\s?")
    private val BULLET_MARKER = Regex("(?m)^\\s*[-*+•]\\s+")
    private val HORIZONTAL_RULE = Regex("(?m)^\\s*(?:[-*_]\\s*){3,}$")
    private val TABLE_SEPARATOR = Regex("(?m)^\\s*\\|?(?:\\s*:?-{2,}:?\\s*\\|)+\\s*:?-{2,}:?\\s*\\|?\\s*$")
    private val BOLD_ITALIC = Regex("(\\*\\*\\*|___|~~|\\*\\*|__)(.+?)\\1")
    private val SINGLE_STAR = Regex("(?<!\\*)\\*(?!\\s)([^*\n]+?)(?<!\\s)\\*(?!\\*)")
    private val SINGLE_UNDERSCORE = Regex("(?<!\\p{L}|_)_(?!\\s)([^_\n]+?)(?<!\\s)_(?!\\p{L}|_)")
    private val INLINE_CODE = Regex("`([^`]+)`")
    private val FOOTNOTE_REF = Regex("\\[\\d+]")
    private val HTML_TAG = Regex("</?[a-zA-Z][^>]*>")
    private val STRAY_MARKUP = Regex("[*#`_~|]+")
    private val HORIZONTAL_SPACE = Regex("[ \\t]+")
    private val BLANK_LINES = Regex("(?:\\r?\\n\\s*){2,}")
    private val MULTI_CHAR_ABBREVS = setOf("tp", "ths", "pgs", "ts", "bs", "gs")

    fun stripMarkdown(text: String): String {
        if (text.isBlank()) return ""
        var s = text.replace("\r\n", "\n")
        s = FENCED_CODE_BLOCK.replace(s, " ")
        s = FENCED_CODE_UNCLOSED.replace(s, " ")
        s = IMAGE_LINK.replace(s, "$1")
        s = MARKDOWN_LINK.replace(s, "$1")
        s = BARE_URL.replace(s, "")
        s = TABLE_SEPARATOR.replace(s, "")
        s = HORIZONTAL_RULE.replace(s, "")
        s = ATX_HEADING.replace(s, "")
        s = BLOCKQUOTE.replace(s, "")
        s = BULLET_MARKER.replace(s, "")
        repeat(2) {
            s = BOLD_ITALIC.replace(s, "$2")
        }
        s = SINGLE_STAR.replace(s, "$1")
        s = SINGLE_UNDERSCORE.replace(s, "$1")
        s = INLINE_CODE.replace(s, "$1")
        s = FOOTNOTE_REF.replace(s, "")
        s = HTML_TAG.replace(s, " ")
        s = STRAY_MARKUP.replace(s, " ")
        s = VelaAudioDsp.normalizeVietnameseForTts(s)
        s = BLANK_LINES.replace(s, "\n")
        s = s.lines().map { HORIZONTAL_SPACE.replace(it, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        return s.trim()
    }

    fun split(text: String): List<String> = chunk(text)

    fun chunk(
        text: String,
        firstMaxChars: Int = FIRST_CHUNK_MAX_CHARS,
        nextMaxChars: Int = NEXT_CHUNK_MAX_CHARS,
    ): List<String> {
        val cleaned = stripMarkdown(text)
        return chunkPreStripped(cleaned, firstMaxChars, nextMaxChars)
    }

    internal fun chunkPreStripped(
        cleaned: String,
        firstMaxChars: Int = FIRST_CHUNK_MAX_CHARS,
        nextMaxChars: Int = NEXT_CHUNK_MAX_CHARS,
    ): List<String> {
        if (cleaned.isBlank()) return emptyList()
        val firstBudget = firstMaxChars.coerceAtLeast(16)
        val nextBudget = nextMaxChars.coerceAtLeast(firstBudget)
        val out = mutableListOf<String>()
        var cursor = 0
        while (cursor < cleaned.length) {
            while (cursor < cleaned.length && cleaned[cursor].isWhitespace()) cursor++
            if (cursor >= cleaned.length) break
            val isFirst = out.isEmpty()
            val budget = if (isFirst) firstBudget else nextBudget
            val remaining = cleaned.length - cursor
            val cut = findCutEnd(cleaned, cursor, budget, isFirst, remaining <= budget)
            val piece = cleaned.substring(cursor, cut).replace('\n', ' ').let { HORIZONTAL_SPACE.replace(it, " ").trim() }
            if (piece.any(Char::isLetterOrDigit)) {
                out += piece
            }
            cursor = cut
        }
        return out
    }

    private fun findCutEnd(
        text: String,
        start: Int,
        budget: Int,
        eagerFirst: Boolean,
        restFitsInBudget: Boolean,
    ): Int {
        val maxEnd = (start + budget).coerceAtMost(text.length)
        var earliestStrong = -1
        var latestStrong = -1
        var latestClause = -1
        var latestSpace = -1
        var hasLetterOrDigit = false

        var i = start
        while (i < maxEnd) {
            val ch = text[i]
            if (ch.isLetterOrDigit()) hasLetterOrDigit = true
            val lenSoFar = i - start + 1
            if (isStrongBoundary(text, i)) {
                if (earliestStrong < 0 && hasLetterOrDigit) {
                    earliestStrong = i + 1
                    if (eagerFirst) return earliestStrong
                }
                if (lenSoFar >= MIN_SUBSEQUENT_SENTENCE_CHARS && hasLetterOrDigit) {
                    latestStrong = i + 1
                } else if (latestStrong < 0 && hasLetterOrDigit) {
                    latestStrong = i + 1
                }
            } else if (isClauseBoundary(text, i) && lenSoFar >= MIN_CLAUSE_CUT_CHARS) {
                latestClause = i + 1
            } else if (ch.isWhitespace()) {
                latestSpace = i + 1
            }
            i++
        }

        if (!eagerFirst && earliestStrong > 0 && (earliestStrong - start) >= MIN_SUBSEQUENT_SENTENCE_CHARS) {
            return earliestStrong
        }
        if (restFitsInBudget) {
            return text.length
        }
        if (latestStrong > start) return latestStrong
        if (latestClause > start) return latestClause
        if (latestSpace > start) return latestSpace
        return clipGraphemeEnd(text, start, maxEnd)
    }

    internal fun isStrongBoundary(text: CharSequence, index: Int): Boolean {
        val ch = text[index]
        if (ch in "。！？!?；;\n…") return true
        if (ch == '.') {
            val prevIsDigit = index > 0 && text[index - 1].isDigit()
            val next = if (index + 1 < text.length) text[index + 1] else null
            val nextIsDigit = next != null && next.isDigit()
            if (prevIsDigit && nextIsDigit) return false
            if (next != null && !next.isWhitespace()) return false
            if (prevIsDigit) {
                var d = index - 1
                while (d >= 0 && text[d].isDigit()) d--
                val digitCount = index - 1 - d
                if (digitCount in 1..3) {
                    var k = d
                    while (k >= 0 && (text[k] == ' ' || text[k] == '\t')) k--
                    if (k < 0 || text[k] == '\n' || text[k] == '\r' || text[k] in ".!?。！？；;:") {
                        return false
                    }
                }
            } else if (index > 0 && text[index - 1].isLetter()) {
                var w = index - 1
                while (w >= 0 && text[w].isLetter()) w--
                val word = text.subSequence(w + 1, index).toString()
                val boundaryBeforeWord = w < 0 || !text[w].isDigit()
                if (boundaryBeforeWord && word.lowercase() in MULTI_CHAR_ABBREVS) {
                    return false
                }
                if ((word == "Q" || word == "P") && (w < 0 || text[w].isWhitespace() || text[w] in ",.;:(-")) {
                    return false
                }
            }
            return next == null || next.isWhitespace()
        }
        return false
    }

    internal fun isClauseBoundary(text: CharSequence, index: Int): Boolean {
        val ch = text[index]
        if (ch in "，、；") return true
        if (ch in ",:") {
            val next = if (index + 1 < text.length) text[index + 1] else null
            return next == null || next.isWhitespace()
        }
        return false
    }

    internal fun clipGraphemeEnd(text: CharSequence, start: Int, maxEnd: Int): Int {
        if (maxEnd >= text.length) return text.length
        val slice = text.subSequence(start, (maxEnd + 4).coerceAtMost(text.length)).toString()
        val limit = maxEnd - start
        val last = GRAPHEME.findAll(slice).takeWhile { it.range.last < limit }.lastOrNull()?.range?.last
        return if (last != null) start + last + 1 else maxEnd
    }
}

/**
 * Incremental sentence-by-sentence streaming auto-reader for live LLM token streams (e.g. `DeskChatOps`)
 * or batch text (`ReadAloud`), keeping a single continuous [VoicePlayer] PCM session open across sentences
 * for low TTFA and gapless playback.
 */
class StreamingAutoReader(
    private val scope: CoroutineScope,
    private val isEnabled: () -> Boolean = { true },
    private val firstMaxChars: Int = FastSpeechChunker.FIRST_CHUNK_MAX_CHARS,
    private val nextMaxChars: Int = FastSpeechChunker.NEXT_CHUNK_MAX_CHARS,
    private val onStopPlayer: () -> Unit = {},
    private val consumeFlow: (suspend (Flow<String>) -> Unit)? = null,
    private val consumeOne: (suspend (String) -> Unit)? = null,
) {
    constructor(
        scope: CoroutineScope,
        speakSentence: suspend (String) -> Unit,
    ) : this(
        scope = scope,
        consumeOne = speakSentence,
    )

    constructor(
        context: Context,
        scope: CoroutineScope,
        player: VoicePlayer = (context.applicationContext as? MikaApp)?.voicePlayer ?: VoicePlayer(context.applicationContext),
        settings: VoiceSettings = VoiceSettings.get(context),
        environment: VoiceModelEnvironment = VoiceModelEnvironment.get(context),
    ) : this(
        scope = scope,
        isEnabled = {
            val st = settings.state.value
            st.enabled && st.autoRead && environment.tts.current() != null
        },
        onStopPlayer = { player.stop() },
        consumeFlow = { sentences ->
            val st = settings.state.value
            val ref = environment.tts.current()
            val protocol = ref?.let { environment.tts.requireModel(it).model.tts?.protocol?.settingsProtocol() }
            if (st.enabled && ref != null && protocol != null) {
                val caps = settings.capabilities(protocol)
                val model = environment.tts.createSpeaker(context.applicationContext ?: context, ref, caps)
                val requests = sentences.map { seg ->
                    TtsRequest(seg, st.voice.ifBlank { null }, st.speed, "wav")
                }
                player.playRequestFlow(model, requests, st.streaming)
            }
        },
    )

    private val lock = Any()
    private val buffer = StringBuilder()
    private val channel = Channel<String>(Channel.UNLIMITED)
    private var totalSpokenChars = 0
    private var maxTotalChars = VoiceSettingsStateLimit.DEFAULT
    private var closed = false
    private var pendingBoundary = false
    private var consumerJob: Job? = null

    @Volatile
    var hasSpoken: Boolean = false
        private set

    fun onDelta(delta: String) {
        if (delta.isEmpty()) return
        val ready = mutableListOf<String>()
        synchronized(lock) {
            if (closed || !isEnabled()) return
            buffer.append(delta)
            val budget = if (!hasSpoken) firstMaxChars else nextMaxChars
            if (pendingBoundary || buffer.length > budget || containsBoundaryTrigger(delta)) {
                drainCompleteSentencesLocked(ready, flushing = false)
            }
            pendingBoundary = buffer.isNotEmpty() && buffer[buffer.length - 1] in ".,:"
            if (ready.isNotEmpty()) {
                ensureConsumerStartedLocked()
                hasSpoken = true
                for (piece in ready) {
                    channel.trySend(piece)
                }
            }
        }
    }

    fun push(delta: String) = onDelta(delta)

    fun append(delta: String) = onDelta(delta)

    fun flush() = finish()

    fun finish() {
        val ready = mutableListOf<String>()
        synchronized(lock) {
            if (closed) return
            closed = true
            if (isEnabled()) {
                drainCompleteSentencesLocked(ready, flushing = true)
                if (ready.isNotEmpty()) {
                    ensureConsumerStartedLocked()
                    hasSpoken = true
                    for (piece in ready) {
                        channel.trySend(piece)
                    }
                }
            } else {
                buffer.clear()
            }
            channel.close()
        }
    }

    suspend fun finishAndAwait() {
        finish()
        consumerJob?.join()
    }

    fun cancel() {
        val job: Job?
        synchronized(lock) {
            closed = true
            buffer.clear()
            job = consumerJob
            consumerJob = null
        }
        channel.cancel()
        job?.cancel()
        if (hasSpoken) {
            runCatching { onStopPlayer() }
        }
    }

    fun stop() = cancel()

    private fun ensureConsumerStartedLocked() {
        if (consumerJob != null) return
        consumerJob = scope.launch {
            try {
                val flowConsumer = consumeFlow
                val singleConsumer = consumeOne
                if (flowConsumer != null) {
                    flowConsumer(channel.consumeAsFlow())
                } else if (singleConsumer != null) {
                    for (sentence in channel) {
                        singleConsumer(sentence)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Swallow background auto-read errors so chat replies never crash.
            }
        }
    }

    private fun drainCompleteSentencesLocked(out: MutableList<String>, flushing: Boolean) {
        if (flushing) {
            val remaining = buffer.toString()
            buffer.clear()
            if (remaining.isBlank()) return
            for (piece in FastSpeechChunker.chunk(
                remaining,
                firstMaxChars = if (!hasSpoken && out.isEmpty()) firstMaxChars else nextMaxChars,
                nextMaxChars = nextMaxChars,
            )) {
                enqueueBoundedLocked(piece, out)
            }
            return
        }

        while (buffer.isNotEmpty() && totalSpokenChars < maxTotalChars) {
            val budget = if (!hasSpoken && out.isEmpty()) firstMaxChars else nextMaxChars
            val cut = findStreamingCutLocked(budget) ?: break
            val rawSlice = buffer.substring(0, cut)
            buffer.delete(0, cut)
            val cleaned = FastSpeechChunker.stripMarkdown(rawSlice).replace('\n', ' ').trim()
            if (cleaned.any(Char::isLetterOrDigit)) {
                for (piece in FastSpeechChunker.chunkPreStripped(cleaned, budget, nextMaxChars)) {
                    enqueueBoundedLocked(piece, out)
                }
            }
        }
    }

    private fun findStreamingCutLocked(budget: Int): Int? {
        val len = buffer.length
        if (len == 0) return null
        val firstFence = findTripleBacktick(0)
        val hasUnclosedFence = firstFence >= 0 && countTripleBackticks(firstFence) % 2 == 1
        if (hasUnclosedFence && firstFence == 0 && len <= MAX_FENCED_BUFFER_HOLD) {
            return null
        }
        val effectiveLen = if (hasUnclosedFence && len <= MAX_FENCED_BUFFER_HOLD) firstFence else len
        val limit = budget.coerceAtMost(effectiveLen)
        var latestClause = -1
        var latestSpace = -1
        var hasLetterOrDigit = false
        for (i in 0 until limit) {
            val ch = buffer[i]
            if (ch.isLetterOrDigit()) hasLetterOrDigit = true
            if (FastSpeechChunker.isStrongBoundary(buffer, i)) {
                // Wait for the character after '.' before committing in streaming mode so "3." + "14" isn't split.
                if (ch == '.' && i == len - 1) return null
                if (hasLetterOrDigit) {
                    return i + 1
                }
            } else if (FastSpeechChunker.isClauseBoundary(buffer, i) && i >= 10) {
                if (ch in ",:" && i == len - 1) continue
                latestClause = i + 1
            } else if (ch.isWhitespace()) {
                latestSpace = i + 1
            }
        }
        // Only force a clause/word split before a strong sentence mark once the streaming buffer exceeds budget.
        if (effectiveLen > budget) {
            if (latestClause > 0) return latestClause
            if (latestSpace > 0) return latestSpace
            return FastSpeechChunker.clipGraphemeEnd(buffer, 0, budget)
        }
        return null
    }

    private fun containsBoundaryTrigger(delta: String): Boolean {
        for (i in 0 until delta.length) {
            val ch = delta[i]
            if (ch.isWhitespace() || ch in ".!?\n\r。！？；;…,:，、") return true
        }
        return false
    }

    private fun findTripleBacktick(start: Int): Int = buffer.indexOf("```", start)

    private fun countTripleBackticks(firstAt: Int): Int {
        var count = 0
        var idx = firstAt
        while (idx >= 0) {
            count++
            idx = buffer.indexOf("```", idx + 3)
        }
        return count
    }

    private companion object {
        const val MAX_FENCED_BUFFER_HOLD = 4_096
    }

    private fun enqueueBoundedLocked(piece: String, out: MutableList<String>) {
        if (totalSpokenChars >= maxTotalChars) return
        val allowed = (maxTotalChars - totalSpokenChars).coerceAtLeast(0)
        val clipped = if (piece.length <= allowed) piece else piece.substring(0, FastSpeechChunker.clipGraphemeEnd(piece, 0, allowed)).trim()
        if (clipped.any(Char::isLetterOrDigit)) {
            totalSpokenChars += clipped.length
            out += clipped
        }
    }

    private object VoiceSettingsStateLimit {
        const val DEFAULT = 2_000
    }
}
