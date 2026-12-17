package com.wangzan101.mika.settings

import android.content.Context
import android.os.SystemClock
import com.wangzan101.mika.core.model.ModelRole
import com.wangzan101.mika.voice.model.SttSelection
import com.wangzan101.mika.voice.model.ThinkModel
import com.wangzan101.mika.voice.model.VoiceAccount
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Predictive TLS 1.3 + HTTP/2 socket pre-warmer for Vela's active LLM, DecisionModel, and STT/TTS endpoints.
 * Reuses [ProviderStore.modelHttp]'s shared [okhttp3.ConnectionPool] so DNS + TCP + TLS handshakes complete
 * before the user finishes speaking or typing. Guarded by a 45-second per-origin socket TTL and a 4-minute
 * Ollama GPU VRAM keep-alive TTL.
 */
object ConnectionWarmer {
    private const val WARM_TTL_MS = 45_000L
    private const val OLLAMA_VRAM_TTL_MS = 240_000L
    private const val PORT_OLLAMA = 11434
    private const val PORT_STT = 8811
    private const val PORT_TTS = 8812
    private const val DEFAULT_OLLAMA_MODEL = "qwen3.5:9b"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastWarmedAtMs = ConcurrentHashMap<String, Long>()
    private val lastOllamaVramAtMs = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    private val warmHttp by lazy {
        ProviderStore.modelHttp.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    private val ollamaVramHttp by lazy {
        ProviderStore.modelHttp.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun warmAll(context: Context) {
        val appContext = context.applicationContext ?: context
        scope.launch(Dispatchers.IO) {
            val store = runCatching { ProviderStore.get(appContext) }.getOrNull()
            val targets = runCatching { collectCandidateUrls(appContext, store) }.getOrDefault(emptySet())
            if (targets.isEmpty()) return@launch

            val now = SystemClock.elapsedRealtime()
            for (url in targets) {
                val origin = originKey(url)
                val prev = lastWarmedAtMs[origin]
                val needsSocketWarm = prev == null || now - prev >= WARM_TTL_MS
                val prevVram = if (url.port == PORT_OLLAMA) lastOllamaVramAtMs[origin] else null
                val needsOllamaVram = url.port == PORT_OLLAMA && (prevVram == null || now - prevVram >= OLLAMA_VRAM_TTL_MS)
                if (!needsSocketWarm && !needsOllamaVram) continue
                if (!inFlight.add(origin)) continue
                val ollamaModel = if (needsOllamaVram) resolveOllamaModel(store, origin) else DEFAULT_OLLAMA_MODEL
                scope.launch {
                    try {
                        warmOrigin(url, origin, needsSocketWarm, needsOllamaVram, ollamaModel)
                    } catch (_: Exception) {
                        // Best-effort socket pre-warm; offline or local endpoints fail silently.
                    } finally {
                        inFlight.remove(origin)
                    }
                }
            }
        }
    }

    private fun warmOrigin(
        url: HttpUrl,
        origin: String,
        needsSocketWarm: Boolean,
        needsOllamaVram: Boolean,
        ollamaModel: String,
    ) {
        if (needsSocketWarm) {
            val req = when (url.port) {
                PORT_STT, PORT_TTS -> Request.Builder()
                    .url(url.newBuilder().encodedPath("/health").query(null).fragment(null).build())
                    .get()
                    .header("User-Agent", ProviderStore.DEFAULT_USER_AGENT)
                    .build()
                PORT_OLLAMA -> Request.Builder()
                    .url(url.newBuilder().encodedPath("/api/tags").query(null).fragment(null).build())
                    .get()
                    .header("User-Agent", ProviderStore.DEFAULT_USER_AGENT)
                    .build()
                else -> Request.Builder()
                    .url(url)
                    .head()
                    .header("User-Agent", ProviderStore.DEFAULT_USER_AGENT)
                    .build()
            }
            warmHttp.newCall(req).execute().close()
            lastWarmedAtMs[origin] = SystemClock.elapsedRealtime()
        }

        if (needsOllamaVram) {
            val generateUrl = url.newBuilder()
                .encodedPath("/api/generate")
                .query(null)
                .fragment(null)
                .build()
            val vramReq = Request.Builder()
                .url(generateUrl)
                .post(buildOllamaKeepAliveJson(ollamaModel).toRequestBody(JSON_MEDIA_TYPE))
                .header("User-Agent", ProviderStore.DEFAULT_USER_AGENT)
                .build()
            ollamaVramHttp.newCall(vramReq).execute().close()
            lastOllamaVramAtMs[origin] = SystemClock.elapsedRealtime()
        }
    }

    internal fun resolveOllamaModel(store: ProviderStore?, origin: String): String {
        if (store != null) {
            for (role in listOf(ModelRole.Main, ModelRole.Light)) {
                store.configFor(role)?.takeIf { matchesOrigin(it.baseUrl, origin) && it.model.isNotBlank() }
                    ?.let { return it.model.trim() }
                store.groupFor(role)?.enabledMembers?.forEach { member ->
                    store.configById(member.configId)
                        ?.takeIf { matchesOrigin(it.baseUrl, origin) && it.model.isNotBlank() }
                        ?.let { return it.model.trim() }
                }
            }
            store.list()
                .firstOrNull { matchesOrigin(it.baseUrl, origin) && it.model.isNotBlank() }
                ?.let { return it.model.trim() }
            store.providers.value
                .firstOrNull { matchesOrigin(it.baseUrl, origin) }
                ?.let { provider ->
                    val firstModel = provider.models?.firstOrNull { it.id.isNotBlank() }?.id
                        ?: provider.verifiedModels.firstOrNull { it.isNotBlank() }
                        ?: provider.typedModels.firstOrNull { it.isNotBlank() }
                    if (!firstModel.isNullOrBlank()) return firstModel.trim()
                }
        }
        return DEFAULT_OLLAMA_MODEL
    }

    internal fun buildOllamaKeepAliveJson(modelId: String): String =
        buildJsonObject {
            put("model", modelId)
            put("prompt", "")
            put("keep_alive", "30m")
        }.toString()

    private fun collectCandidateUrls(context: Context, store: ProviderStore?): Set<HttpUrl> {
        val urls = LinkedHashSet<HttpUrl>()
        val seenOrigins = HashSet<String>()

        fun addRaw(raw: String?) {
            val parsed = normalizeHttpUrl(raw) ?: return
            if (seenOrigins.add(originKey(parsed))) {
                urls += parsed
            }
        }

        // 1. Active LLM roles (Main, Light, Vision, groups, first fallback)
        if (store != null) {
            for (role in listOf(ModelRole.Main, ModelRole.Light, ModelRole.Vision)) {
                addRaw(store.configFor(role)?.baseUrl)
                store.groupFor(role)?.enabledMembers?.take(2)?.forEach { member ->
                    addRaw(store.configById(member.configId)?.baseUrl)
                }
            }
            store.roles.value.mainFallbacks.firstOrNull()?.let { id ->
                addRaw(store.configById(id)?.baseUrl)
            }
        }

        // 2. Optional DecisionModel endpoint
        runCatching {
            val decision = DecisionSettings.get(context).state.value
            if (decision.enabled && decision.endpoint.isNotBlank()) {
                addRaw(decision.endpoint)
            }
        }

        // 3. Active STT, TTS, Realtime & Own Think endpoints
        runCatching {
            val voiceEnv = VoiceModelEnvironment.get(context)
            val snap = voiceEnv.catalog.state.value
            val selections = snap.selections

            if (selections.think == ThinkModel.Own) {
                selections.thinkOwnConfigId?.let { id -> addRaw(store?.configById(id)?.baseUrl) }
            }

            (selections.stt as? SttSelection.Model)?.ref?.let { ref ->
                val model = snap.models.firstOrNull { it.serviceId == ref.serviceId && it.id == ref.modelId }
                addRaw(model?.stt?.endpoint)
                addServiceProviderUrl(store, snap.services.firstOrNull { it.id == ref.serviceId }?.account, ::addRaw)
            }

            selections.tts?.let { ref ->
                val model = snap.models.firstOrNull { it.serviceId == ref.serviceId && it.id == ref.modelId }
                addRaw(model?.tts?.endpoint)
                addServiceProviderUrl(store, snap.services.firstOrNull { it.id == ref.serviceId }?.account, ::addRaw)
            }

            selections.realtime?.let { ref ->
                val model = snap.models.firstOrNull { it.serviceId == ref.serviceId && it.id == ref.modelId }
                addRaw(model?.realtime?.endpoint)
                addServiceProviderUrl(store, snap.services.firstOrNull { it.id == ref.serviceId }?.account, ::addRaw)
            }
        }

        return urls
    }

    private fun addServiceProviderUrl(
        store: ProviderStore?,
        account: VoiceAccount?,
        sink: (String?) -> Unit,
    ) {
        if (store != null && account is VoiceAccount.ExistingProvider) {
            sink(store.provider(account.providerId)?.baseUrl)
        }
    }

    private fun normalizeHttpUrl(raw: String?): HttpUrl? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val httpFormatted = when {
            trimmed.startsWith("wss://", ignoreCase = true) -> "https://" + trimmed.substring(6)
            trimmed.startsWith("ws://", ignoreCase = true) -> "http://" + trimmed.substring(5)
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> return null
        }
        return httpFormatted.toHttpUrlOrNull()
    }

    private fun matchesOrigin(rawBaseUrl: String?, origin: String): Boolean {
        val parsed = normalizeHttpUrl(rawBaseUrl) ?: return false
        return originKey(parsed) == origin
    }

    private fun originKey(url: HttpUrl): String = "${url.scheme}://${url.host}:${url.port}"
}
