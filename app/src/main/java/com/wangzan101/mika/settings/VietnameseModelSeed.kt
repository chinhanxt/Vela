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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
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
 * and device loopback (`http://127.0.0.1:11434/v1`), prefers `qwen3.5:9b` (with tool calling + vision),
 * and binds `Main` + `Light` roles automatically so System 1 and System 2 both work out of the box.
 */
object VietnameseModelSeed {
    private const val PREFERRED_MODEL = "qwen3.5:9b"
    private const val DEFAULT_LOCAL_CONTEXT_TOKENS = 16_384
    private const val PROBE_TIMEOUT_MS = 2_500L

    private val seeding = AtomicBoolean(false)
    private val connectMutex = Mutex()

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
                val candidates = candidateBaseUrls()
                if (candidates.isEmpty()) return@withLock false

                val winner = coroutineScope {
                    val results = Channel<Pair<String, List<ListedModel>>?>(candidates.size)
                    for (baseUrl in candidates) {
                        launch {
                            val valid = try {
                                val models = probeModels(store, baseUrl)
                                if (selectBestChatModel(models) != null) baseUrl to models else null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                null
                            }
                            results.trySend(valid)
                        }
                    }
                    var found: Pair<String, List<ListedModel>>? = null
                    repeat(candidates.size) {
                        val item = results.receive()
                        if (item != null) {
                            found = item
                            coroutineContext.cancelChildren()
                            return@coroutineScope found
                        }
                    }
                    found
                } ?: return@withLock false

                val (winningUrl, allModels) = winner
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
                    baseUrl = winningUrl,
                    apiKey = "",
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

    internal fun candidateBaseUrls(vnHost: String = BuildConfig.VN_VOICE_HOST): List<String> = buildList {
        add("http://10.0.2.2:11434/v1")
        ollamaUrlFromHost(vnHost)?.let(::add)
        add("http://127.0.0.1:11434/v1")
    }.distinct()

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

    private suspend fun probeModels(store: ProviderStore, baseUrl: String): List<ListedModel> {
        val headers = mapOf("User-Agent" to store.userAgent)
        return try {
            val result = withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                if (store.modelLister === ProviderStore.DEFAULT_MODEL_LISTER) {
                    fastProbeCatalog.openAiCompat(baseUrl, apiKey = null, headers = headers)
                } else {
                    store.modelLister(ProviderConfig.Kind.OpenAiCompat, baseUrl, null, headers)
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
