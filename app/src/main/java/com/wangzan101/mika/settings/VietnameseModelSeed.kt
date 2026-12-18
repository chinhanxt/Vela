package com.wangzan101.mika.settings

import android.content.Context
import com.wangzan101.mika.BuildConfig
import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ListedModel
import com.wangzan101.mika.core.model.ModelCatalog
import com.wangzan101.mika.core.model.ModelListResult
import com.wangzan101.mika.core.model.ModelRole
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * First-boot zero-config local Ollama / OpenAI-compatible server discovery for Vela.
 *
 * When no model provider is configured (`store.providers.value.isEmpty() && !store.roles.value.hasMain`),
 * probes emulator-host Ollama (`http://10.0.2.2:11434/v1`), configured LAN server (`${BuildConfig.VN_VOICE_HOST}:11434/v1`),
 * the laptop's GPU brain behind the voice tunnel (`${BuildConfig.VN_VOICE_TUNNEL}/llm/v1`, Bearer = the voice key)
 * and device loopback (`http://127.0.0.1:11434/v1`), prefers `qwen3.5:9b` (with tool calling + vision),
 * and binds `Main` + `Light` roles automatically so System 1 and System 2 both work out of the box.
 */
/** One place to look for the brain; [apiKey] is sent as Bearer when not empty (the tunnel gate wants it). */
internal data class LlmCandidate(val baseUrl: String, val apiKey: String = "")

object VietnameseModelSeed {
    private const val PREFERRED_MODEL = "qwen3.5:9b"
    private const val DEFAULT_LOCAL_CONTEXT_TOKENS = 16_384
    internal const val PROBE_TIMEOUT_MS = 2_500L

    private val seeding = AtomicBoolean(false)
    private val connectMutex = Mutex()
    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val fastProbeCatalog by lazy {
        val fastClient = ProviderStore.shortHttp.newBuilder()
            .connectTimeout(1_800, TimeUnit.MILLISECONDS)
            .readTimeout(2_200, TimeUnit.MILLISECONDS)
            .callTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
        ModelCatalog(fastClient)
    }

    private val NON_CHAT_MARKERS = listOf("embed", "rerank", "bge-", "nomic-embed", "mxbai-embed", "whisper", "tts")
    private val MULTIMODAL_MARKERS = listOf(
        "qwen3.5", "qwen2.5-vl", "qwen2-vl", "-vl", ":vl", "vision", "gemma3", "llava", "minicpm-v", "pixtral",
    )

    fun seedIfEmpty(context: Context, store: ProviderStore, scope: CoroutineScope) {
        if (store.providers.value.isNotEmpty() || store.roles.value.hasMain) return
        if (!seeding.compareAndSet(false, true)) return
        val appContext = context.applicationContext ?: context
        try {
            val job = scope.launch(Dispatchers.IO) {
                if (store.providers.value.isNotEmpty() || store.roles.value.hasMain) return@launch
                if (quickConnectLocal(store, onlyIfUnconfigured = true)) {
                    ConnectionWarmer.warmAll(appContext)
                }
            }
            job.invokeOnCompletion { seeding.set(false) }
        } catch (t: Throwable) {
            seeding.set(false)
            throw t
        }
    }

    suspend fun quickConnectLocal(store: ProviderStore): Boolean =
        quickConnectLocal(store, onlyIfUnconfigured = false)

    private suspend fun quickConnectLocal(store: ProviderStore, onlyIfUnconfigured: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            connectMutex.withLock {
                if (onlyIfUnconfigured && (store.providers.value.isNotEmpty() || store.roles.value.hasMain)) {
                    return@withLock false
                }
                val candidates = candidates()
                if (candidates.isEmpty()) return@withLock false

                val winner = race(candidates) { probeModels(store, it) } ?: return@withLock false

                val (winningCandidate, allModels) = winner
                val chosen = selectBestChatModel(allModels) ?: return@withLock false

                if (onlyIfUnconfigured && (store.providers.value.isNotEmpty() || store.roles.value.hasMain)) {
                    return@withLock false
                }

                val hasVision = chosen.vision ?: MULTIMODAL_MARKERS.any { chosen.id.contains(it, ignoreCase = true) }
                val hasReasoning = chosen.reasoning ?: chosen.id.startsWith("qwen3", ignoreCase = true)
                val caps = Capabilities(
                    toolCalls = true,
                    vision = hasVision,
                    contextTokens = chosen.contextTokens?.takeIf { it > 0 } ?: DEFAULT_LOCAL_CONTEXT_TOKENS,
                    reasoning = hasReasoning,
                )

                val enrichedModels = allModels.map { m ->
                    if (m.id.startsWith("qwen3", ignoreCase = true) && m.reasoningEfforts == null) {
                        m.copy(reasoning = true, reasoningEfforts = listOf("none", "low", "medium", "high"))
                    } else {
                        m
                    }
                }

                val provider = store.connect(
                    name = "Ollama",
                    kind = ProviderConfig.Kind.OpenAiCompat,
                    baseUrl = winningCandidate.baseUrl,
                    apiKey = winningCandidate.apiKey,
                    models = enrichedModels,
                    verified = setOf(chosen.id),
                )

                val mainSet = store.use(ModelRole.Main, provider.id, chosen.id, caps)
                store.use(ModelRole.Light, provider.id, chosen.id, caps)
                if (hasReasoning) {
                    store.setReasoningEffort(ModelRole.Main, "none")
                    store.setReasoningEffort(ModelRole.Light, "none")
                }
                if (hasVision) {
                    store.setModelVision(provider.id, chosen.id, true)
                    store.choose(ModelRole.Vision, RoleChoice.SameAsMain)
                }
                mainSet
            }
        }

    /** Emulator, LAN, tunnel, loopback. Only the tunnel candidate carries the key. */
    internal fun candidates(
        vnHost: String = BuildConfig.VN_VOICE_HOST,
        tunnel: String = BuildConfig.VN_VOICE_TUNNEL,
        key: String = BuildConfig.VN_VOICE_KEY,
    ): List<LlmCandidate> = buildList {
        add(LlmCandidate("http://10.0.2.2:11434/v1"))
        ollamaUrlFromHost(vnHost)?.let { add(LlmCandidate(it)) }
        tunnelLlmUrl(tunnel)?.let { add(LlmCandidate(it, key.trim())) }
        add(LlmCandidate("http://127.0.0.1:11434/v1"))
    }.distinctBy { it.baseUrl }

    /** `https://<tunnel host>/llm/v1`: the laptop gate strips `/llm` and forwards to Ollama. Tunnels are https. */
    internal fun tunnelLlmUrl(rawTunnel: String): String? {
        val trimmed = rawTunnel.trim().trimEnd('/').ifEmpty { return null }
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val scheme = withScheme.substringBefore("://")
        val authority = withScheme.substringAfter("://").substringBefore('/')
        if (authority.isBlank()) return null
        return "$scheme://$authority/llm/v1"
    }

    /**
     * First candidate whose model list has a chat model wins. Written like `VietnameseVoice.raceHosts`: the losers
     * are left behind, not waited for, so a socket that never answers (a dead tunnel, an emulator address on a
     * real phone) cannot hold the winner back; nobody answering ends after [timeoutMs].
     */
    internal suspend fun race(
        candidates: List<LlmCandidate>,
        timeoutMs: Long = PROBE_TIMEOUT_MS,
        probe: suspend (LlmCandidate) -> List<ListedModel>,
    ): Pair<LlmCandidate, List<ListedModel>>? {
        if (candidates.isEmpty()) return null
        val result = CompletableDeferred<Pair<LlmCandidate, List<ListedModel>>?>()
        val remaining = AtomicInteger(candidates.size)
        val tries = candidates.map { candidate ->
            probeScope.launch {
                val models = try {
                    probe(candidate)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyList()
                }
                if (selectBestChatModel(models) != null) {
                    result.complete(candidate to models)
                } else if (remaining.decrementAndGet() == 0) {
                    result.complete(null)
                }
            }
        }
        val winner = withTimeoutOrNull(timeoutMs) { result.await() }
        tries.forEach { it.cancel() }
        return winner
    }

    internal fun ollamaUrlFromHost(rawHost: String): String? {
        val trimmed = rawHost.trim().trimEnd('/').ifEmpty { return null }
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val scheme = withScheme.substringBefore("://")
        val afterScheme = withScheme.substringAfter("://").substringBefore('/')
        val hostOnly = if (afterScheme.startsWith("[")) {
            // IPv6 literal [::1]:port
            afterScheme.substringBeforeLast("]") + "]"
        } else {
            afterScheme.substringBefore(':')
        }
        if (hostOnly.isBlank()) return null
        return "$scheme://$hostOnly:11434/v1"
    }

    internal fun selectBestChatModel(models: List<ListedModel>): ListedModel? {
        if (models.isEmpty()) return null
        val chatModels = models.filter { m ->
            m.usable && m.chat != false && NON_CHAT_MARKERS.none { m.id.contains(it, ignoreCase = true) }
        }
        if (chatModels.isEmpty()) return null

        return chatModels.firstOrNull { it.id.equals(PREFERRED_MODEL, ignoreCase = true) }
            ?: chatModels.firstOrNull { it.id.startsWith("qwen3.5:", ignoreCase = true) || it.id.startsWith("qwen3.5-", ignoreCase = true) }
            ?: chatModels.firstOrNull { it.id.startsWith("qwen3", ignoreCase = true) || it.id.startsWith("qwen2.5", ignoreCase = true) }
            ?: chatModels.firstOrNull { it.toolCalls == true }
            ?: chatModels.first()
    }

    private suspend fun probeModels(store: ProviderStore, candidate: LlmCandidate): List<ListedModel> {
        val headers = mapOf("User-Agent" to store.userAgent)
        val baseUrl = candidate.baseUrl
        val apiKey = candidate.apiKey.ifEmpty { null }
        return try {
            val result = withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                if (store.modelLister === ProviderStore.DEFAULT_MODEL_LISTER) {
                    fastProbeCatalog.openAiCompat(baseUrl, apiKey = apiKey, headers = headers)
                } else {
                    store.modelLister(ProviderConfig.Kind.OpenAiCompat, baseUrl, apiKey, headers)
                }
            }
            (result as? ModelListResult.Ok)?.models.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
}
