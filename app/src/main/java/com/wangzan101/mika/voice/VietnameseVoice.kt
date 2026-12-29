package com.wangzan101.mika.voice

import android.os.Looper
import com.wangzan101.mika.BuildConfig
import com.wangzan101.mika.settings.ProviderStore
import com.wangzan101.mika.settings.VoiceSettings
import com.wangzan101.mika.voice.model.SttBinding
import com.wangzan101.mika.voice.model.SttProtocol
import com.wangzan101.mika.voice.model.SttSelection
import com.wangzan101.mika.voice.model.SttSelectionController
import com.wangzan101.mika.voice.model.TtsBinding
import com.wangzan101.mika.voice.model.TtsProtocol
import com.wangzan101.mika.voice.model.TtsSelectionController
import com.wangzan101.mika.voice.model.VoiceAccount
import com.wangzan101.mika.voice.model.VoiceAccountManager
import com.wangzan101.mika.voice.model.VoiceCapability
import com.wangzan101.mika.voice.model.VoiceCredentials
import com.wangzan101.mika.voice.model.VoiceModel
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import com.wangzan101.mika.voice.model.VoiceModelRef
import com.wangzan101.mika.voice.model.VoiceService
import com.wangzan101.mika.voice.ondevice.OnDeviceAuto
import com.wangzan101.mika.voice.ondevice.OnDeviceCatalog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal const val VN_VOICE_SERVICE = "vn-voice"
internal const val VN_STT_MODEL_ID = "phowhisper-medium"
internal const val VN_TTS_MODEL_ID = "vieneu-v3-turbo"
internal const val DEFAULT_VIENEU_VOICE = "Trúc Ly"

internal val VN_STT_REF = VoiceModelRef(VN_VOICE_SERVICE, VN_STT_MODEL_ID, VoiceCapability.STT)
internal val VN_TTS_REF = VoiceModelRef(VN_VOICE_SERVICE, VN_TTS_MODEL_ID, VoiceCapability.TTS)

/** All 25 built-in Vietnamese voices served by VieNeu-TTS v3 Turbo. */
val VIENEU_VOICES: List<String> = listOf(
    "Trúc Ly",
    "Mai Anh",
    "Thùy Dung",
    "Ngọc Huyền",
    "Ngọc Trân",
    "Thiện Minh",
    "Hải Đăng",
    "Quang Sơn",
    "Thiền Tâm Đức",
    "Adam bựa",
    "Minh Đức",
    "Phạm Tuyên",
    "Thái Sơn",
    "Xuân Vĩnh",
    "Thanh Bình",
    "Ngọc Linh",
    "Đoan Trang",
    "Thục Đoan",
    "Minh Triết",
    "Mỹ Duyên",
    "Quỳnh Anh",
    "Đức Trí",
    "Kim Thanh",
    "Adam",
    "Quốc Tuấn",
)

/**
 * Races emulator host alias (`http://10.0.2.2`), configured LAN host (`BuildConfig.VN_VOICE_HOST`),
 * and loopback (`http://127.0.0.1` for `adb reverse`) against `/health` within 600ms, self-healing
 * `vn-voice` catalog endpoints on startup and caching reachability for zero-blocking pre-flight fallback.
 */
object VnVoiceHostProber {
    /** The race ends when the first host answers; the tunnel over mobile data needs more than a home network. */
    const val PROBE_TIMEOUT_MS = 1_500L
    const val EMULATOR_HOST = "http://10.0.2.2"
    const val LOOPBACK_HOST = "http://127.0.0.1"
    private const val STALE_MS = 15_000L

    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val probeLock = Any()
    private val probeInFlight = AtomicBoolean(false)

    private val http: OkHttpClient by lazy {
        ProviderStore.modelHttp.newBuilder()
            .connectTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    @Volatile
    var hostReachable: Boolean? = null
        internal set

    @Volatile
    var lastReachableHost: String? = null
        internal set

    @Volatile
    private var lastProbedAtMs: Long = 0L

    fun normalizeHost(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val schemeEnd = withScheme.indexOf("://")
        val authorityAndPath = withScheme.substring(schemeEnd + 3)
        val authority = authorityAndPath.substringBefore('/')
        val hostOnly = if (authority.startsWith("[")) {
            authority.substringBeforeLast("]:").let { if (it.endsWith("]")) it else "$it]" }
        } else {
            authority.substringBefore(':')
        }
        return if (hostOnly.isBlank()) "" else "${withScheme.substring(0, schemeEnd)}://$hostOnly"
    }

    /** The two endpoints on [host]: ports at home; one https address split by path behind the tunnel. */
    internal fun endpoints(host: String): Pair<String, String> =
        if (host.startsWith("https://", ignoreCase = true)) "$host/v1" to "$host/v1" else "$host:8811/v1" to "$host:8812/v1"

    fun candidates(
        configuredHost: String,
        currentEndpoint: String? = null,
        tunnel: String = BuildConfig.VN_VOICE_TUNNEL,
    ): List<String> = buildList {
        val current = currentEndpoint?.let(::normalizeHost).orEmpty()
        val configured = normalizeHost(configuredHost)
        if (EMULATOR_HOST !in this) add(EMULATOR_HOST)
        if (configured.isNotEmpty() && configured !in this) add(configured)
        if (current.isNotEmpty() && current !in this) add(current)
        if (LOOPBACK_HOST !in this) add(LOOPBACK_HOST)
        // last and slowest: at home the network address answers first and wins the race
        normalizeHost(tunnel).takeIf { it.isNotEmpty() && it !in this }?.let(::add)
    }

    suspend fun raceHosts(
        candidates: List<String>,
        timeoutMs: Long = PROBE_TIMEOUT_MS,
        checkHealth: suspend (String) -> Boolean = ::defaultHealthCheck,
    ): String? {
        val normalized = candidates.map(::normalizeHost).filter { it.isNotEmpty() }.distinct()
        if (normalized.isEmpty()) return null
        // the losers are left behind, not waited for: a blocking socket that cannot be cancelled (an emulator
        // address on a real phone) used to hold the winner back past the limit, and the home server read as away
        val result = CompletableDeferred<String?>()
        val remaining = AtomicInteger(normalized.size)
        val tries = normalized.map { candidate ->
            probeScope.launch {
                val ok = runCatching { checkHealth(candidate) }.getOrDefault(false)
                if (ok) {
                    result.complete(candidate)
                } else if (remaining.decrementAndGet() == 0) {
                    result.complete(null)
                }
            }
        }
        val winner = withTimeoutOrNull(timeoutMs) { result.await() }
        tries.forEach { it.cancel() }
        synchronized(probeLock) {
            lastProbedAtMs = System.currentTimeMillis()
            hostReachable = winner != null
            if (winner != null) lastReachableHost = winner
        }
        return winner
    }

    suspend fun probeAndHeal(
        environment: VoiceModelEnvironment,
        configuredHost: String = BuildConfig.VN_VOICE_HOST,
        timeoutMs: Long = PROBE_TIMEOUT_MS,
        checkHealth: suspend (String) -> Boolean = ::defaultHealthCheck,
    ): String? {
        val snapshot = environment.catalog.state.value
        if (snapshot.error != null || snapshot.services.none { it.id == VN_VOICE_SERVICE }) return null
        val currentSttEndpoint = snapshot.models
            .firstOrNull { it.serviceId == VN_VOICE_SERVICE && it.id == VN_STT_MODEL_ID }
            ?.stt?.endpoint
        val winner = raceHosts(candidates(configuredHost, currentSttEndpoint), timeoutMs, checkHealth)
        if (winner != null) {
            healCatalogEndpoints(environment, winner)
        }
        wireInstalledOnDeviceSttFallback(environment)
        return winner
    }

    internal fun healCatalogEndpoints(environment: VoiceModelEnvironment, rawWinner: String) {
        val winner = normalizeHost(rawWinner)
        if (winner.isEmpty()) return
        val snapshot = environment.catalog.state.value
        if (snapshot.error != null) return
        val (sttEndpoint, ttsEndpoint) = endpoints(winner)
        snapshot.models.firstOrNull { it.serviceId == VN_VOICE_SERVICE && it.id == VN_STT_MODEL_ID }?.let { sttModel ->
            val stt = sttModel.stt
            if (stt != null && stt.endpoint != sttEndpoint) {
                environment.catalog.upsertModel(sttModel.copy(stt = stt.copy(endpoint = sttEndpoint)))
            }
        }
        environment.catalog.state.value.models
            .firstOrNull { it.serviceId == VN_VOICE_SERVICE && it.id == VN_TTS_MODEL_ID }
            ?.let { ttsModel ->
                val tts = ttsModel.tts
                if (tts != null && tts.endpoint != ttsEndpoint) {
                    environment.catalog.upsertModel(ttsModel.copy(tts = tts.copy(endpoint = ttsEndpoint)))
                }
            }
    }

    /**
     * Non-blocking pre-flight check safe to call on the Android main thread.
     * Returns false when the latest probe determined the `vn-voice` host is unreachable,
     * while kicking off an asynchronous background re-probe when stale.
     */
    fun isEndpointReachable(endpoint: String): Boolean {
        val now = System.currentTimeMillis()
        val (cached, fresh) = synchronized(probeLock) {
            val c = hostReachable
            c to (c != null && now - lastProbedAtMs < STALE_MS)
        }
        if (fresh) {
            return cached!!
        }
        val onMainThread = runCatching { Looper.getMainLooper()?.isCurrentThread == true }.getOrDefault(false)
        val base = normalizeHost(endpoint)
        if (onMainThread) {
            if (base.isNotEmpty() && probeInFlight.compareAndSet(false, true)) {
                try {
                    val job = probeScope.launch {
                        try {
                            raceHosts(candidates(BuildConfig.VN_VOICE_HOST, base))
                        } finally {
                            probeInFlight.set(false)
                        }
                    }
                    if (job.isCancelled) probeInFlight.set(false)
                } catch (t: Throwable) {
                    probeInFlight.set(false)
                    throw t
                }
            }
            return cached != false
        }
        if (base.isEmpty()) return cached != false
        val startedAt = System.currentTimeMillis()
        val prevProbedAt = synchronized(probeLock) { lastProbedAtMs }
        val ok = probeUrlSync("$base:8811/health")
        return synchronized(probeLock) {
            if (lastProbedAtMs == prevProbedAt || lastProbedAtMs < startedAt) {
                lastProbedAtMs = System.currentTimeMillis()
                hostReachable = ok
                if (ok) lastReachableHost = base
                ok
            } else {
                hostReachable ?: ok
            }
        }
    }

    private suspend fun defaultHealthCheck(baseHost: String): Boolean = withContext(Dispatchers.IO) {
        if (baseHost.startsWith("https://", ignoreCase = true)) probeUrlSync("$baseHost/health")
        else probeUrlSync("$baseHost:8811/health") || probeUrlSync("$baseHost:8812/health")
    }

    private fun probeUrlSync(url: String): Boolean = runCatching {
        val req = Request.Builder().url(url).get().build()
        http.newCall(req).execute().use { resp -> resp.isSuccessful }
    }.getOrDefault(false)
}

/**
 * Bản tiếng Việt: nối sẵn PhoWhisper (nghe, cổng 8811) và VieNeu (đọc, cổng 8812) trên máy chủ nhà.
 * Địa chỉ và khóa lấy lúc build từ local.properties; để trống thì không làm gì.
 * Chỉ khai một lần, sau đó người dùng đổi trong Cài đặt thì giữ nguyên lựa chọn của họ.
 */
internal fun seedVietnameseVoice(
    environment: VoiceModelEnvironment,
    voiceSettings: VoiceSettings? = null,
    scope: CoroutineScope? = null,
    host: String = BuildConfig.VN_VOICE_HOST,
    key: String = BuildConfig.VN_VOICE_KEY,
) {
    if (host.isBlank()) return phoneOnlyVoice(environment, voiceSettings)
    val store = environment.credentialStore ?: return
    val cleanHost = VnVoiceHostProber.normalizeHost(host)
    val snapshot = environment.catalog.state.value
    if (cleanHost.isBlank() || snapshot.error != null) return

    val alreadySeeded = snapshot.services.any { it.id == VN_VOICE_SERVICE }
    if (!alreadySeeded) {
        VoiceAccountManager(environment.catalog, store).saveVoiceAccount(
            VoiceService(VN_VOICE_SERVICE, VN_VOICE_SERVICE_NAME, VoiceAccount.VoiceOwned(VN_VOICE_SERVICE)),
            VoiceCredentials(apiKey = key),
        )
        environment.catalog.upsertModel(
            VoiceModel(
                serviceId = VN_VOICE_SERVICE,
                id = VN_STT_MODEL_ID,
                displayName = "PhoWhisper",
                stt = SttBinding(SttProtocol.AudioTranscriptions, endpoint = "$cleanHost:8811/v1", language = "vi"),
            ),
        )
        environment.catalog.upsertModel(
            VoiceModel(
                serviceId = VN_VOICE_SERVICE,
                id = VN_TTS_MODEL_ID,
                displayName = "VieNeu",
                tts = TtsBinding(
                    protocol = TtsProtocol.OpenAiSpeech,
                    endpoint = "$cleanHost:8812/v1",
                    voice = DEFAULT_VIENEU_VOICE,
                    voices = VIENEU_VOICES,
                ),
            ),
        )
        environment.stt.select(VN_STT_REF)
        environment.tts.select(VN_TTS_REF)
        environment.catalog.setFallback(VoiceCapability.TTS, 0, TtsSelectionController.SYSTEM_TTS_REF)
        wireInstalledOnDeviceSttFallback(environment)
        leadWithZipformer(environment, voiceSettings)
        configureVietnameseVoiceSettings(voiceSettings)
    } else {
        // One-time upgrade for catalogs seeded before the 25-voice & fallback migration, preserving user selections.
        val existingTts = snapshot.models.firstOrNull { it.serviceId == VN_VOICE_SERVICE && it.id == VN_TTS_MODEL_ID }
        val binding = existingTts?.tts
        if (existingTts != null && binding != null && binding.voices.isEmpty()) {
            environment.catalog.upsertModel(
                existingTts.copy(
                    tts = binding.copy(
                        voice = binding.voice.ifBlank { DEFAULT_VIENEU_VOICE },
                        voices = VIENEU_VOICES,
                    ),
                ),
            )
            val currentSelections = environment.catalog.state.value.selections
            if (currentSelections.tts == VN_TTS_REF && currentSelections.ttsFallbacks.isEmpty()) {
                environment.catalog.setFallback(VoiceCapability.TTS, 0, TtsSelectionController.SYSTEM_TTS_REF)
            }
            configureVietnameseVoiceSettings(voiceSettings)
        }
        // 旧名字太长(「Tiếng Việt (PhoWhisper, VieNeu)」),每个选项下面都重复一遍:换成短名
        snapshot.services.firstOrNull { it.id == VN_VOICE_SERVICE }
            ?.takeIf { it.name != VN_VOICE_SERVICE_NAME }
            ?.let { environment.catalog.upsertService(it.copy(name = VN_VOICE_SERVICE_NAME)) }
        wireInstalledOnDeviceSttFallback(environment)
        leadWithZipformer(environment, voiceSettings)
    }

    scope?.launch(Dispatchers.IO) {
        VnVoiceHostProber.probeAndHeal(environment, cleanHost)
    }
}

/** 家里那台语音服务器在设置里的名字。 */
const val VN_VOICE_SERVICE_NAME = "Máy chủ Vela"

/** A package without a home server: Vela reads aloud with the phone's own Vietnamese voice. Set once, later changes are the user's. */
private fun phoneOnlyVoice(environment: VoiceModelEnvironment, voiceSettings: VoiceSettings?) {
    val current = environment.catalog.state.value
    if (current.error != null) return
    // put over a package that knew the home server: nothing waits for that server any more, and its key goes
    val had = current.services.any { it.id == VN_VOICE_SERVICE }
    if (had) {
        if (current.selections.tts == VN_TTS_REF) environment.tts.select(TtsSelectionController.SYSTEM_TTS_REF)
        if ((current.selections.stt as? SttSelection.Model)?.ref == VN_STT_REF) environment.stt.select(resolveInstalledOnDevicePackRef(environment) ?: SttSelectionController.SYSTEM_STT_REF)
        environment.credentialStore?.let { VoiceAccountManager(environment.catalog, it).deleteVoiceService(VN_VOICE_SERVICE) }
        return
    }
    val settings = voiceSettings?.takeIf { it.state.value.voice.isBlank() } ?: return
    environment.tts.select(TtsSelectionController.SYSTEM_TTS_REF)
    configureVietnameseVoiceSettings(settings)
}

private fun configureVietnameseVoiceSettings(voiceSettings: VoiceSettings?) {
    voiceSettings?.apply {
        setEnabled(true)
        setStreaming(true)
        setAutoRead(true)
        setSpeakTool(true)
        if (state.value.voice.isBlank()) {
            setVoice(DEFAULT_VIENEU_VOICE)
        }
    }
}

internal fun wireInstalledOnDeviceSttFallback(environment: VoiceModelEnvironment) {
    val current = environment.catalog.state.value
    if (current.error != null) return
    if ((current.selections.stt as? SttSelection.Model)?.ref != VN_STT_REF) return
    val packRef = resolveInstalledOnDevicePackRef(environment) ?: return
    val first = current.selections.sttFallbacks.firstOrNull()
    // an offline pack set up earlier gives way to the one recommended for Vietnamese once that is installed
    // (Dolphin got about a quarter of the words wrong where Zipformer got one in ten)
    if (first != null && (first == packRef || !OnDeviceCatalog.isOnDevice(first))) return
    environment.catalog.setFallback(VoiceCapability.STT, 0, packRef)
}

/**
 * Measured on a Galaxy A17 (Dec 2026): the offline Zipformer pack got 4 words in 100 wrong on real recordings and
 * every short answer right ("không", "đồng ý", "dừng lại"), in about 0.3 s, with no network. Once it is installed it
 * leads and the home server backs it up. Only once per phone: choosing the server again later is kept.
 */
internal fun leadWithZipformer(environment: VoiceModelEnvironment, voiceSettings: VoiceSettings?) {
    val settings = voiceSettings ?: return
    val current = environment.catalog.state.value
    if (current.error != null) return
    if ((current.selections.stt as? SttSelection.Model)?.ref != VN_STT_REF) return
    val packRef = resolveInstalledOnDevicePackRef(environment) ?: return
    if (packRef.modelId != ZIPFORMER_VI || !settings.firstTime("zipformer_leads")) return
    environment.stt.select(packRef)
    environment.catalog.setFallback(VoiceCapability.STT, 0, VN_STT_REF)
}

private const val ZIPFORMER_VI = "zipformer-vi-int8"

internal fun resolveInstalledOnDevicePackRef(environment: VoiceModelEnvironment): VoiceModelRef? {
    OnDeviceAuto.installedPack(environment, "vi-VN")?.let { return OnDeviceCatalog.ref(it) }
    val onDeviceModels = environment.catalog.state.value.models.filter {
        it.serviceId == OnDeviceCatalog.SERVICE_ID && it.stt?.protocol == SttProtocol.OnDevice
    }
    if (onDeviceModels.isEmpty()) return null
    // When VoicePackStore is absent (e.g. catalog-only unit test), prefer Vietnamese-capable packs registered in catalog.
    if (environment.voicePacks == null) {
        val preferred = listOf("zipformer-vi-int8", "dolphin-base-ctc-int8", "whisper-small-int8", "whisper-base-int8")
        val picked = preferred.firstNotNullOfOrNull { id -> onDeviceModels.firstOrNull { it.id == id } }
            ?: onDeviceModels.first()
        return OnDeviceCatalog.ref(picked.id)
    }
    return null
}
