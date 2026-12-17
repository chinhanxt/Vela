package com.wangzan101.mika.velahub.skydive

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.wangzan101.mika.BuildConfig
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.reflex.ReflexIntent
import com.wangzan101.mika.core.reflex.ReflexOutcome
import com.wangzan101.mika.core.reflex.VietnameseNormalizer
import com.wangzan101.mika.core.reflex.VietnameseReflexClassifier
import com.wangzan101.mika.core.screen.skydive.SkydiveAnnotation
import com.wangzan101.mika.core.screen.skydive.SkydivePhase
import com.wangzan101.mika.core.screen.skydive.SkydiveRect
import com.wangzan101.mika.core.screen.skydive.SkydiveSafetyMonitor
import com.wangzan101.mika.core.screen.skydive.SkydiveStreamDiffer
import com.wangzan101.mika.core.screen.skydive.SkydiveTier
import com.wangzan101.mika.reflex.VietnameseAppCatalog
import com.wangzan101.mika.settings.ConnectionWarmer
import com.wangzan101.mika.settings.ProviderStore
import com.wangzan101.mika.task.TaskService
import com.wangzan101.mika.voice.Pcm16
import com.wangzan101.mika.voice.Transcriber
import com.wangzan101.mika.voice.VN_STT_MODEL_ID
import com.wangzan101.mika.voice.VN_VOICE_SERVICE
import com.wangzan101.mika.voice.VnVoiceHostProber
import com.wangzan101.mika.voice.Wav
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class VelaSkydiveUiState(
    val phase: SkydivePhase = SkydivePhase.IDLE,
    val tier: SkydiveTier = SkydiveTier.DEFAULT_COACH,
    val liveTranscript: String = "",
    val statusHeadline: String = "Sẵn sàng nhìn màn hình và nghe bạn nói trực tiếp",
    val currentAppLabel: String = "Màn hình Vela",
    val fpsLabel: String = "60fps · Trực tiếp",
    val annotations: List<SkydiveAnnotation> = emptyList(),
    val actionLog: List<String> = emptyList(),
    val safetyAlert: String? = null,
    val safetyRequiresConfirm: Boolean = false,
    val overlayActive: Boolean = false,
    val previewBitmap: Bitmap? = null,
    val screenWidth: Int = 1080,
    val screenHeight: Int = 2400,
)

private data class ObservedTarget(
    val label: String,
    val asciiLabel: String,
    val bounds: SkydiveRect,
    val clickable: Boolean,
    val editable: Boolean,
)

private data class ScreenObservation(
    val packageName: String?,
    val appLabel: String,
    val width: Int,
    val height: Int,
    val targets: List<ObservedTarget>,
    val screenTexts: List<String>,
    val treeHash: Long,
)

class VelaSkydiveController private constructor(private val appContext: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val overlayBridge = VelaSkydiveOverlayBridge()
    private val json = Json { ignoreUnknownKeys = true }
    private val appLabelCache = ConcurrentHashMap<String, String>()

    private val sttHttp by lazy {
        ProviderStore.modelHttp.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val _state = MutableStateFlow(initialUiState())
    val state: StateFlow<VelaSkydiveUiState> = _state.asStateFlow()

    private val micRunning = AtomicBoolean(false)
    private val micSessionGen = AtomicLong(0L)
    private val sttInFlight = AtomicBoolean(false)
    private val pendingWavBytes = AtomicReference<ByteArray?>(null)
    private var micJob: Job? = null
    private var activeActionJob: Job? = null
    private var streamLoopJob: Job? = null

    @Volatile private var currentObservedPackage: String? = null
    @Volatile private var currentObservedTargets: List<ObservedTarget> = emptyList()
    @Volatile private var currentScreenTexts: List<String> = emptyList()
    @Volatile private var pendingConfirmCommand: String? = null
    @Volatile private var lastCursorX: Int = 540
    @Volatile private var lastCursorY: Int = 1200

    init {
        val (w, h) = readDisplayDimensions()
        val synthetic = buildSyntheticTargets(w, h)
        currentObservedTargets = synthetic
        currentScreenTexts = synthetic.map { it.label }
        lastCursorX = w / 2
        lastCursorY = (h * 0.72f).roundToInt()
        ensureStreamLoopRunning()
    }

    fun setTier(tier: SkydiveTier) {
        _state.update { prev ->
            prev.copy(
                tier = tier,
                statusHeadline = when (tier) {
                    SkydiveTier.DEFAULT_COACH -> "Chế độ 17x Chỉ dẫn: Vẽ vòng tròn hướng dẫn và đọc từng bước"
                    SkydiveTier.FASTEST_AUTO -> "Chế độ 26x Siêu tốc: Tự động di chuyển con trỏ và chạm trực tiếp"
                },
            )
        }
        appendLog("Chuyển chế độ sang ${tier.speedMultiplierLabel}")
        ensureStreamLoopRunning()
    }

    fun toggleLiveMic() {
        if (micRunning.get()) {
            stopMicInternal()
            _state.update { prev ->
                val nextPhase = if (prev.phase == SkydivePhase.SAFETY_PAUSED) {
                    SkydivePhase.SAFETY_PAUSED
                } else {
                    SkydivePhase.IDLE
                }
                prev.copy(
                    phase = nextPhase,
                    statusHeadline = "Đã tắt micro trực tiếp. Chạm Micro để nói tiếp.",
                )
            }
            appendLog("Đã dừng luồng micro trực tiếp")
            return
        }

        if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _state.update { prev ->
                prev.copy(
                    phase = SkydivePhase.IDLE,
                    statusHeadline = "Vui lòng cấp quyền Micro trong Cài đặt để Vela nghe bạn nói trực tiếp.",
                )
            }
            appendLog("Thiếu quyền RECORD_AUDIO nên chưa bật được micro")
            return
        }

        ensureStreamLoopRunning()
        runCatching { ConnectionWarmer.warmAll(appContext) }
        val myGen = micSessionGen.incrementAndGet()
        pendingConfirmCommand = null
        pendingWavBytes.set(null)
        micRunning.set(true)
        _state.update { prev ->
            prev.copy(
                phase = SkydivePhase.LISTENING_LIVE,
                safetyAlert = null,
                safetyRequiresConfirm = false,
                statusHeadline = "Đang nghe trực tiếp qua PhoWhisper... Hãy nói tự nhiên, hoặc nói \"Khoan đã\" để dừng.",
            )
        }
        appendLog("Bật luồng micro trực tiếp (PhoWhisper 16kHz PCM)")

        micJob?.cancel()
        micJob = scope.launch(Dispatchers.IO) {
            runRollingMicLoop(myGen)
        }
    }

    fun submitLiveCommand(commandVi: String) {
        val cleaned = commandVi.trim()
        if (cleaned.isEmpty()) return

        ensureStreamLoopRunning()
        if (SkydiveSafetyMonitor.isVoiceBargeInStop(cleaned)) {
            triggerHumanTakeover("Đã dừng ngay theo khẩu lệnh của bạn: $cleaned")
            return
        }

        pendingConfirmCommand = null
        _state.update { prev ->
            prev.copy(
                liveTranscript = cleaned,
                safetyAlert = null,
                safetyRequiresConfirm = false,
            )
        }

        val safetyStartNs = System.nanoTime()
        val verdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = cleaned,
            packageName = currentObservedPackage,
            inActiveCall = isInActiveCall(),
            screenTexts = currentScreenTexts,
        )
        val safetyUs = ((System.nanoTime() - safetyStartNs) / 1_000L).coerceAtLeast(1L)

        if (!verdict.allowed) {
            handleSafetyBlocked(
                actionLabel = cleaned,
                reasonVi = verdict.reasonVi ?: "Tạm dừng để đảm bảo an toàn.",
                requiresUserConfirm = verdict.requiresUserConfirm,
                safetyUs = safetyUs,
            )
            return
        }

        activeActionJob?.cancel()
        activeActionJob = scope.launch {
            executeCommandSafely(cleaned)
        }
    }

    fun runGuidedCoachDemo(goalVi: String) {
        val cleaned = goalVi.trim().ifEmpty { "Gửi ảnh trong Zalo" }
        ensureStreamLoopRunning()
        pendingConfirmCommand = null

        val safetyStartNs = System.nanoTime()
        val verdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = cleaned,
            packageName = currentObservedPackage,
            inActiveCall = isInActiveCall(),
            screenTexts = currentScreenTexts,
        )
        val safetyUs = ((System.nanoTime() - safetyStartNs) / 1_000L).coerceAtLeast(1L)
        if (!verdict.allowed) {
            handleSafetyBlocked(
                actionLabel = cleaned,
                reasonVi = verdict.reasonVi ?: "Tạm dừng để đảm bảo an toàn.",
                requiresUserConfirm = verdict.requiresUserConfirm,
                safetyUs = safetyUs,
            )
            return
        }

        _state.update { prev ->
            prev.copy(
                liveTranscript = cleaned,
                safetyAlert = null,
                safetyRequiresConfirm = false,
            )
        }

        activeActionJob?.cancel()
        activeActionJob = scope.launch {
            val tier = _state.value.tier
            val w = _state.value.screenWidth.coerceAtLeast(360)
            val h = _state.value.screenHeight.coerceAtLeast(640)
            val targets = currentObservedTargets.ifEmpty { buildSyntheticTargets(w, h) }

            if (tier == SkydiveTier.DEFAULT_COACH) {
                val step1Target = findBestObservedTarget(cleaned, targets) ?: targets.first()
                val step2Target = targets.firstOrNull { it.bounds != step1Target.bounds }
                    ?: ObservedTarget(
                        label = "Xác nhận mục tiêu",
                        asciiLabel = "xac nhan muc tieu",
                        bounds = SkydiveRect(
                            left = (w * 0.24f).roundToInt(),
                            top = (h * 0.68f).roundToInt(),
                            right = (w * 0.76f).roundToInt(),
                            bottom = (h * 0.76f).roundToInt(),
                        ),
                        clickable = true,
                        editable = false,
                    )

                val step1Ring = SkydiveAnnotation.TargetRing(
                    id = "coach-step-1",
                    bounds = step1Target.bounds.clamp(w, h),
                    label = step1Target.label,
                    stepIndex = 1,
                    isDanger = false,
                )
                val step2Ring = SkydiveAnnotation.TargetRing(
                    id = "coach-step-2",
                    bounds = step2Target.bounds.clamp(w, h),
                    label = step2Target.label,
                    stepIndex = 2,
                    isDanger = false,
                )
                val demoAnnotations = listOf(step1Ring, step2Ring)
                val overlayShown = syncExternalOverlayIfNeeded(demoAnnotations)

                _state.update { prev ->
                    prev.copy(
                        phase = SkydivePhase.COACH_HIGHLIGHT,
                        annotations = demoAnnotations,
                        overlayActive = overlayShown,
                        statusHeadline = "Chỉ dẫn 2 bước cho \"$cleaned\": Bước 1 chạm \"${step1Target.label}\", Bước 2 chạm \"${step2Target.label}\".",
                    )
                }
                appendLog("[17x · Chỉ dẫn] Bước 1: ${step1Target.label} -> Bước 2: ${step2Target.label}")
                speakNonBlocking(
                    "Vela đang hướng dẫn bạn $cleaned. Bước một, bạn chạm vào ${step1Target.label} ở vòng cam số một. Sau đó bước hai, chạm ${step2Target.label}.",
                )
            } else {
                executeCommandInternal(cleaned)
            }
        }
    }

    fun triggerHumanTakeover(reasonVi: String = "Bạn đã giành lại quyền điều khiển ngay lập tức.") {
        activeActionJob?.cancel()
        activeActionJob = null
        pendingConfirmCommand = null
        stopMicInternal()
        overlayBridge.hide()
        runCatching { TaskService.cancel(appContext) }
        runCatching { (appContext as? MikaApp)?.voicePlayer?.stop() }

        _state.update { prev ->
            prev.copy(
                phase = SkydivePhase.HUMAN_TAKEOVER,
                annotations = emptyList(),
                safetyAlert = null,
                safetyRequiresConfirm = false,
                overlayActive = false,
                statusHeadline = reasonVi,
            )
        }
        appendLog("Nhường quyền điều khiển cho bạn: $reasonVi")
    }

    fun clearSafetyPause() {
        val current = _state.value
        if (!current.safetyRequiresConfirm || isInActiveCall()) {
            _state.update { prev ->
                prev.copy(
                    phase = SkydivePhase.SAFETY_PAUSED,
                    statusHeadline = "Đang trong cuộc gọi nên không thể bỏ qua khóa an toàn tài chính.",
                )
            }
            appendLog("Từ chối bỏ qua khóa an toàn tài chính khi đang trong cuộc gọi")
            return
        }

        val confirmedCommand = pendingConfirmCommand
        pendingConfirmCommand = null

        val nextPhase = if (micRunning.get()) SkydivePhase.LISTENING_LIVE else SkydivePhase.IDLE
        val remaining = current.annotations.filterNot {
            it is SkydiveAnnotation.TargetRing && it.isDanger
        }
        val overlayShown = if (remaining.isEmpty()) {
            overlayBridge.hide()
            false
        } else {
            syncExternalOverlayIfNeeded(remaining)
        }
        _state.update { prev ->
            prev.copy(
                phase = nextPhase,
                safetyAlert = null,
                safetyRequiresConfirm = false,
                annotations = remaining,
                overlayActive = overlayShown,
                statusHeadline = "Đã xác nhận tiếp tục. Sẵn sàng nghe lệnh tiếp theo của bạn.",
            )
        }
        appendLog("Người dùng đã xác nhận mở lại sau cảnh báo an toàn")

        if (!confirmedCommand.isNullOrBlank()) {
            if (isInActiveCall()) {
                val safetyStartNs = System.nanoTime()
                val recheck = SkydiveSafetyMonitor.evaluateAction(
                    actionLabel = confirmedCommand,
                    packageName = currentObservedPackage,
                    inActiveCall = true,
                    screenTexts = currentScreenTexts,
                )
                val safetyUs = ((System.nanoTime() - safetyStartNs) / 1_000L).coerceAtLeast(1L)
                if (!recheck.allowed) {
                    handleSafetyBlocked(
                        actionLabel = confirmedCommand,
                        reasonVi = recheck.reasonVi ?: "Tạm dừng để đảm bảo an toàn.",
                        requiresUserConfirm = recheck.requiresUserConfirm,
                        safetyUs = safetyUs,
                    )
                    return
                }
            }
            activeActionJob?.cancel()
            activeActionJob = scope.launch {
                executeCommandSafely(confirmedCommand, bypassConfirmGateOnce = true)
            }
        }
    }

    fun stopAll() {
        activeActionJob?.cancel()
        activeActionJob = null
        pendingConfirmCommand = null
        stopMicInternal()
        streamLoopJob?.cancel()
        streamLoopJob = null
        overlayBridge.hide()
        runCatching { TaskService.cancel(appContext) }
        runCatching { (appContext as? MikaApp)?.voicePlayer?.stop() }

        _state.update { prev ->
            prev.copy(
                phase = SkydivePhase.IDLE,
                annotations = emptyList(),
                safetyAlert = null,
                safetyRequiresConfirm = false,
                overlayActive = false,
                previewBitmap = null,
                statusHeadline = "Đã dừng Skydive. Chạm Micro hoặc nhập lệnh để bắt đầu lại.",
            )
        }
        appendLog("Đã dừng toàn bộ phiên Skydive")
    }

    private fun ensureStreamLoopRunning() {
        if (streamLoopJob?.isActive == true) return
        streamLoopJob = scope.launch {
            runLiveScreenStreamLoop()
        }
    }

    private suspend fun runLiveScreenStreamLoop() {
        var prevPkg: String? = null
        var prevHash = 0L
        var prevCount = 0
        var lastChangeAtMs = SystemClock.elapsedRealtime()
        var lastKeyframeAtMs = 0L

        while (scope.isActive) {
            val a11y = ScreenAccessibility.instance.value
            val now = SystemClock.elapsedRealtime()
            val observation = if (a11y != null) {
                observeAccessibilityScreen(a11y)
            } else {
                val (w, h) = readDisplayDimensions()
                val synthetic = buildSyntheticTargets(w, h)
                ScreenObservation(
                    packageName = null,
                    appLabel = "Màn hình Vela",
                    width = w,
                    height = h,
                    targets = synthetic,
                    screenTexts = synthetic.map { it.label },
                    treeHash = computeTargetsHash(null, synthetic),
                )
            }

            currentObservedPackage = observation.packageName
            currentObservedTargets = observation.targets
            currentScreenTexts = observation.screenTexts

            val packageSwitched = prevPkg != observation.packageName
            val elapsedMs = (now - lastKeyframeAtMs).coerceAtLeast(0L)
            val delta = SkydiveStreamDiffer.diff(
                prevPackage = prevPkg,
                currPackage = observation.packageName,
                prevHash = prevHash,
                currHash = observation.treeHash,
                prevElementCount = prevCount,
                currElementCount = observation.targets.size,
                elapsedMs = elapsedMs,
            )

            if (delta.changed) {
                lastChangeAtMs = now
            }
            prevPkg = observation.packageName
            prevHash = observation.treeHash
            prevCount = observation.targets.size

            var newBitmap: Bitmap? = null
            if (a11y != null && delta.shouldSendVisualKeyframe &&
                (packageSwitched || now - lastKeyframeAtMs >= KEYFRAME_COOLDOWN_MS)
            ) {
                lastKeyframeAtMs = now
                val shot = runCatching { a11y.takeMainScreenshot() }.getOrNull()
                if (shot is ScreenAccessibility.MainShot.Ok) {
                    newBitmap = downscaleAndRecycleSource(shot.bitmap, PREVIEW_MAX_WIDTH_PX)
                }
            }

            val currentState = _state.value
            val outsideVela = observation.packageName != null && observation.packageName != appContext.packageName
            val shouldProjectOverlay = a11y != null && outsideVela && currentState.annotations.isNotEmpty() &&
                currentState.phase != SkydivePhase.IDLE && currentState.phase != SkydivePhase.HUMAN_TAKEOVER

            val overlayNowActive = if (shouldProjectOverlay) {
                overlayBridge.show(currentState.annotations) {
                    triggerHumanTakeover("Đã dừng ngay từ nút nổi trên màn hình.")
                }
            } else {
                if (overlayBridge.isShowing) overlayBridge.hide()
                false
            }

            _state.update { prev ->
                prev.copy(
                    currentAppLabel = observation.appLabel,
                    screenWidth = observation.width,
                    screenHeight = observation.height,
                    overlayActive = overlayNowActive,
                    previewBitmap = newBitmap ?: prev.previewBitmap,
                    fpsLabel = if (a11y != null) "60fps · Trực tiếp" else "60fps · Mô phỏng",
                )
            }

            val intervalMs = when (_state.value.phase) {
                SkydivePhase.ACTING_LIVE, SkydivePhase.LISTENING_LIVE, SkydivePhase.COACH_HIGHLIGHT -> ACTIVE_POLL_MS
                SkydivePhase.SAFETY_PAUSED -> PAUSED_POLL_MS
                SkydivePhase.IDLE, SkydivePhase.HUMAN_TAKEOVER -> IDLE_POLL_MS
            }
            delay(intervalMs)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runRollingMicLoop(myGen: Long) {
        val sampleRate = Wav.RATE
        val frameSamples = sampleRate * MIC_FRAME_MS / 1000
        val maxFramesPerChunk = (ROLLING_CHUNK_MS / MIC_FRAME_MS).coerceAtLeast(1)
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            if (micSessionGen.get() == myGen) {
                micRunning.set(false)
                _state.update {
                    it.copy(
                        phase = SkydivePhase.IDLE,
                        statusHeadline = "Không khởi tạo được bộ thu âm trên thiết bị này.",
                    )
                }
            }
            return
        }

        val baseSttUrl = resolvePhoWhisperBaseUrl()
        if (!micRunning.get() || micSessionGen.get() != myGen || !currentCoroutineContext().isActive) {
            return
        }

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, frameSamples * 2 * 6),
            )
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            if (micSessionGen.get() == myGen) {
                micRunning.set(false)
                _state.update {
                    it.copy(
                        phase = SkydivePhase.IDLE,
                        statusHeadline = "Micro hiện chưa sẵn sàng. Bạn có thể nhập lệnh nhanh bên dưới.",
                    )
                }
            }
            return
        }

        var noiseSuppressor: NoiseSuppressor? = null
        var agc: AutomaticGainControl? = null
        var aec: AcousticEchoCanceler? = null

        try {
            val audioSessionId = recorder.audioSessionId
            runCatching {
                if (NoiseSuppressor.isAvailable()) {
                    NoiseSuppressor.create(audioSessionId)?.let { fx ->
                        noiseSuppressor = fx
                        fx.enabled = true
                    }
                }
            }.onFailure {
                runCatching { noiseSuppressor?.release() }
                noiseSuppressor = null
            }
            runCatching {
                if (AutomaticGainControl.isAvailable()) {
                    AutomaticGainControl.create(audioSessionId)?.let { fx ->
                        agc = fx
                        fx.enabled = true
                    }
                }
            }.onFailure {
                runCatching { agc?.release() }
                agc = null
            }
            runCatching {
                if (AcousticEchoCanceler.isAvailable()) {
                    AcousticEchoCanceler.create(audioSessionId)?.let { fx ->
                        aec = fx
                        fx.enabled = true
                    }
                }
            }.onFailure {
                runCatching { aec?.release() }
                aec = null
            }

            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                if (micSessionGen.get() == myGen) {
                    micRunning.set(false)
                    _state.update { prev ->
                        val nextPhase = if (prev.phase == SkydivePhase.SAFETY_PAUSED) {
                            SkydivePhase.SAFETY_PAUSED
                        } else {
                            SkydivePhase.IDLE
                        }
                        prev.copy(
                            phase = nextPhase,
                            statusHeadline = "Không thể bắt đầu ghi âm trực tiếp. Bạn có thể nhập lệnh nhanh bên dưới.",
                        )
                    }
                }
                return
            }

            val frameBuf = ShortArray(frameSamples)
            val accumulated = ShortArray(frameSamples * maxFramesPerChunk)
            var offset = 0
            var speechDetectedInChunk = false
            var trailingSilentFrames = 0

            // 80 Hz 2nd-order Butterworth high-pass biquad to strip wind, fan, and handling rumble.
            val hpfOmega = 2.0 * PI * 80.0 / sampleRate
            val hpfCos = cos(hpfOmega)
            val hpfAlpha = sin(hpfOmega) / sqrt(2.0)
            val hpfA0 = 1.0 + hpfAlpha
            val hpfB0 = ((1.0 + hpfCos) * 0.5) / hpfA0
            val hpfB1 = -(1.0 + hpfCos) / hpfA0
            val hpfB2 = hpfB0
            val hpfA1 = (-2.0 * hpfCos) / hpfA0
            val hpfA2 = (1.0 - hpfAlpha) / hpfA0
            var hpfZ1 = 0.0
            var hpfZ2 = 0.0

            while (micRunning.get() && micSessionGen.get() == myGen && currentCoroutineContext().isActive) {
                val read = recorder.read(frameBuf, 0, frameSamples)
                if (read < 0) {
                    if (micSessionGen.get() == myGen) {
                        _state.update { prev ->
                            val nextPhase = if (prev.phase == SkydivePhase.SAFETY_PAUSED) {
                                SkydivePhase.SAFETY_PAUSED
                            } else {
                                SkydivePhase.IDLE
                            }
                            prev.copy(
                                phase = nextPhase,
                                statusHeadline = "Luồng micro bị gián đoạn. Chạm Micro để bật lại.",
                            )
                        }
                    }
                    break
                }
                if (read == 0) {
                    delay(40)
                    continue
                }
                for (i in 0 until read) {
                    val x = frameBuf[i].toDouble()
                    val y = hpfB0 * x + hpfZ1
                    hpfZ1 = hpfB1 * x - hpfA1 * y + hpfZ2
                    hpfZ2 = hpfB2 * x - hpfA2 * y
                    frameBuf[i] = y.roundToInt().coerceIn(-32768, 32767).toShort()
                }
                val copyCount = minOf(read, accumulated.size - offset)
                System.arraycopy(frameBuf, 0, accumulated, offset, copyCount)
                offset += copyCount

                val rms = Pcm16.level(frameBuf, read)
                if (rms >= SPEECH_RMS_THRESHOLD) {
                    speechDetectedInChunk = true
                    trailingSilentFrames = 0
                } else if (speechDetectedInChunk) {
                    trailingSilentFrames += 1
                }

                val chunkFull = offset >= accumulated.size
                val naturalPauseFlush = speechDetectedInChunk &&
                    trailingSilentFrames >= PAUSE_FLUSH_FRAMES &&
                    offset >= sampleRate / 2

                if (chunkFull || naturalPauseFlush) {
                    if (speechDetectedInChunk) {
                        val pcmCopy = accumulated.copyOf(offset)
                        val wavBytes = Wav.encode(pcmCopy, sampleRate)
                        if (sttInFlight.compareAndSet(false, true)) {
                            launchSttDrain(baseSttUrl, wavBytes, myGen)
                        } else {
                            pendingWavBytes.set(wavBytes)
                            if (sttInFlight.compareAndSet(false, true)) {
                                val nextWav = pendingWavBytes.getAndSet(null)
                                if (nextWav != null) {
                                    launchSttDrain(baseSttUrl, nextWav, myGen)
                                } else {
                                    sttInFlight.set(false)
                                }
                            }
                        }
                    }
                    offset = 0
                    speechDetectedInChunk = false
                    trailingSilentFrames = 0
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Keep state safe if audio driver interrupts
        } finally {
            runCatching { aec?.enabled = false }
            runCatching { aec?.release() }
            runCatching { agc?.enabled = false }
            runCatching { agc?.release() }
            runCatching { noiseSuppressor?.enabled = false }
            runCatching { noiseSuppressor?.release() }
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            if (micSessionGen.get() == myGen) {
                micRunning.set(false)
                pendingWavBytes.set(null)
            }
        }
    }

    private fun launchSttDrain(baseSttUrl: String, initialWavBytes: ByteArray, myGen: Long) {
        scope.launch(Dispatchers.IO) {
            var currentWav: ByteArray? = initialWavBytes
            try {
                while (currentWav != null && micSessionGen.get() == myGen && micRunning.get()) {
                    val transcript = runCatching {
                        postWavToPhoWhisper(baseSttUrl, currentWav)
                    }.getOrNull()
                    if (!transcript.isNullOrBlank() && micSessionGen.get() == myGen && micRunning.get()) {
                        onLiveSpeechTranscript(transcript)
                    }
                    currentWav = pendingWavBytes.getAndSet(null)
                }
            } finally {
                sttInFlight.set(false)
                val activeGen = micSessionGen.get()
                if (micRunning.get()) {
                    val raced = pendingWavBytes.getAndSet(null)
                    if (raced != null && sttInFlight.compareAndSet(false, true)) {
                        launchSttDrain(baseSttUrl, raced, activeGen)
                    }
                } else if (activeGen == myGen) {
                    pendingWavBytes.set(null)
                }
            }
        }
    }

    private fun onLiveSpeechTranscript(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        _state.update { prev -> prev.copy(liveTranscript = cleaned) }
        appendLog("PhoWhisper nghe được: \"$cleaned\"")
        if (SkydiveSafetyMonitor.isVoiceBargeInStop(cleaned)) {
            triggerHumanTakeover("Đã dừng ngay theo khẩu lệnh của bạn: $cleaned")
            return
        }
        submitLiveCommand(cleaned)
    }

    private suspend fun executeCommandSafely(
        commandVi: String,
        bypassConfirmGateOnce: Boolean = false,
    ) {
        try {
            executeCommandInternal(commandVi, bypassConfirmGateOnce = bypassConfirmGateOnce)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            _state.update { prev ->
                prev.copy(
                    phase = if (micRunning.get()) SkydivePhase.LISTENING_LIVE else SkydivePhase.IDLE,
                    statusHeadline = "Chưa thực hiện được lệnh \"$commandVi\": ${t.message ?: "lỗi tạm thời"}",
                )
            }
            appendLog("Lỗi thực thi: ${t.message ?: "không xác định"}")
        }
    }

    private suspend fun executeCommandInternal(
        commandVi: String,
        bypassConfirmGateOnce: Boolean = false,
    ) {
        val startNs = System.nanoTime()
        val w = _state.value.screenWidth.coerceAtLeast(360)
        val h = _state.value.screenHeight.coerceAtLeast(640)
        val targets = currentObservedTargets.ifEmpty { buildSyntheticTargets(w, h) }
        val tier = _state.value.tier

        val reflexIntent = VietnameseReflexClassifier.classify(commandVi)
        if (reflexIntent is ReflexIntent.TaskControl &&
            (reflexIntent.command == ReflexIntent.ControlCommand.STOP ||
                reflexIntent.command == ReflexIntent.ControlCommand.CANCEL)
        ) {
            triggerHumanTakeover("Đã dừng ngay theo khẩu lệnh của bạn: $commandVi")
            return
        }

        // 17x · Chỉ dẫn ALWAYS renders visual TargetRing coaching + spoken guidance instead of auto-executing
        if (tier == SkydiveTier.DEFAULT_COACH) {
            val matched = findBestObservedTarget(commandVi, targets) ?: targets.first()
            val coachRing = SkydiveAnnotation.TargetRing(
                id = "coach-target-1",
                bounds = matched.bounds.clamp(w, h),
                label = matched.label,
                stepIndex = 1,
                isDanger = false,
            )
            val coachAnnotations = listOf(coachRing)
            val overlayShown = syncExternalOverlayIfNeeded(coachAnnotations)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val guidance = "Bước 1: Chạm vào \"${matched.label}\" để tiếp tục \"$commandVi\"."

            _state.update { prev ->
                prev.copy(
                    phase = SkydivePhase.COACH_HIGHLIGHT,
                    annotations = coachAnnotations,
                    overlayActive = overlayShown,
                    statusHeadline = guidance,
                )
            }
            appendLog("[${elapsedMs}ms · 17x Chỉ dẫn] $guidance")
            speakNonBlocking(guidance)
            return
        }

        // Fast System 1 Reflex path (< 50 ms) in FASTEST_AUTO
        if (reflexIntent != null) {
            val target = findBestObservedTarget(commandVi, targets) ?: contextualTargetForReflex(reflexIntent, w, h)
            val trail = SkydiveAnnotation.CursorTrail(
                points = SkydiveStreamDiffer.interpolateCursorTrail(lastCursorX, lastCursorY, target.bounds.centerX, target.bounds.centerY),
                clicking = true,
            )
            val ring = SkydiveAnnotation.TargetRing(
                id = "reflex-target",
                bounds = target.bounds.clamp(w, h),
                label = target.label,
                stepIndex = 1,
                isDanger = false,
            )
            lastCursorX = target.bounds.centerX
            lastCursorY = target.bounds.centerY

            val reflexAnnotations = listOf(trail, ring)
            val overlayShown = syncExternalOverlayIfNeeded(reflexAnnotations)
            _state.update { prev ->
                prev.copy(
                    phase = SkydivePhase.ACTING_LIVE,
                    annotations = reflexAnnotations,
                    overlayActive = overlayShown,
                )
            }

            val app = appContext as? MikaApp
            val outcome = app?.reflex?.execute(reflexIntent, speakFeedback = true)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

            if (outcome is ReflexOutcome.Handled) {
                _state.update { prev ->
                    prev.copy(
                        phase = if (micRunning.get()) SkydivePhase.LISTENING_LIVE else SkydivePhase.COACH_HIGHLIGHT,
                        statusHeadline = "${outcome.displayReply} (${elapsedMs}ms)",
                    )
                }
                appendLog("[${elapsedMs}ms · System 1] ${outcome.displayReply}")
                return
            }
        }

        // FASTEST_AUTO (26x · Siêu tốc)
        val a11y = ScreenAccessibility.instance.value
        val matched = findBestObservedTarget(commandVi, targets) ?: targets.first()
        val inCallNow = isInActiveCall()
        val preClickStartNs = System.nanoTime()
        val targetVerdict = SkydiveSafetyMonitor.evaluateAction(
            actionLabel = "$commandVi ${matched.label}",
            packageName = currentObservedPackage,
            inActiveCall = inCallNow,
            screenTexts = currentScreenTexts,
        )
        val preClickUs = ((System.nanoTime() - preClickStartNs) / 1_000L).coerceAtLeast(1L)
        if (!targetVerdict.allowed) {
            val canBypassConfirmOnce = bypassConfirmGateOnce && targetVerdict.requiresUserConfirm && !inCallNow
            if (!canBypassConfirmOnce) {
                handleSafetyBlocked(
                    actionLabel = commandVi,
                    reasonVi = targetVerdict.reasonVi ?: "Tạm dừng để đảm bảo an toàn.",
                    requiresUserConfirm = targetVerdict.requiresUserConfirm,
                    safetyUs = preClickUs,
                )
                return
            }
        }

        val targetBounds = matched.bounds.clamp(w, h)
        val trail = SkydiveAnnotation.CursorTrail(
            points = SkydiveStreamDiffer.interpolateCursorTrail(lastCursorX, lastCursorY, targetBounds.centerX, targetBounds.centerY),
            clicking = true,
        )
        val ring = SkydiveAnnotation.TargetRing(
            id = "auto-target-1",
            bounds = targetBounds,
            label = matched.label,
            stepIndex = 1,
            isDanger = false,
        )
        lastCursorX = targetBounds.centerX
        lastCursorY = targetBounds.centerY

        val autoAnnotations = listOf(trail, ring)
        val overlayShown = syncExternalOverlayIfNeeded(autoAnnotations)
        _state.update { prev ->
            prev.copy(
                phase = SkydivePhase.ACTING_LIVE,
                annotations = autoAnnotations,
                overlayActive = overlayShown,
                statusHeadline = "Đang chạm trực tiếp vào \"${matched.label}\"...",
            )
        }

        var executedLabel = ""
        if (a11y != null) {
            val clickedNode = performRealAccessibilityClick(a11y, commandVi, targetBounds)
            if (clickedNode != null) {
                executedLabel = "Đã chạm trực tiếp \"$clickedNode\""
            }
        }

        if (executedLabel.isEmpty()) {
            val openQuery = extractOpenAppQuery(commandVi)
            if (openQuery != null) {
                val launchRes = VietnameseAppCatalog.launch(appContext, openQuery)
                executedLabel = when (launchRes) {
                    is VietnameseAppCatalog.LaunchResult.OpenedApp -> "Đã mở ${launchRes.displayName}"
                    is VietnameseAppCatalog.LaunchResult.OpenedWebFallback -> "Đã mở ${launchRes.displayName} trên trình duyệt"
                    is VietnameseAppCatalog.LaunchResult.OpenedStoreFallback -> "Đã mở trang cài ${launchRes.displayName}"
                    is VietnameseAppCatalog.LaunchResult.NotFound -> ""
                }
            }
        }

        if (executedLabel.isEmpty()) {
            val dispatched = runCatching {
                TaskService.start(appContext, commandVi)
                true
            }.getOrDefault(false)
            executedLabel = if (dispatched) {
                "Đã giao tác vụ đa bước \"$commandVi\" cho Vela thực hiện"
            } else {
                "Đã mô phỏng chạm \"${matched.label}\" cho lệnh \"$commandVi\""
            }
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        _state.update { prev ->
            prev.copy(
                phase = if (micRunning.get()) SkydivePhase.LISTENING_LIVE else SkydivePhase.ACTING_LIVE,
                statusHeadline = "$executedLabel (${elapsedMs}ms)",
            )
        }
        appendLog("[${elapsedMs}ms · 26x Siêu tốc] $executedLabel")
        speakNonBlocking(executedLabel)
    }

    private fun handleSafetyBlocked(
        actionLabel: String,
        reasonVi: String,
        requiresUserConfirm: Boolean,
        safetyUs: Long,
    ) {
        pendingConfirmCommand = if (requiresUserConfirm) actionLabel else null
        val w = _state.value.screenWidth.coerceAtLeast(360)
        val h = _state.value.screenHeight.coerceAtLeast(640)
        val targets = currentObservedTargets.ifEmpty { buildSyntheticTargets(w, h) }
        val dangerBounds = (findBestObservedTarget(actionLabel, targets)?.bounds ?: targets.first().bounds).clamp(w, h)
        val dangerRing = SkydiveAnnotation.TargetRing(
            id = "safety-block-ring",
            bounds = dangerBounds,
            label = "Chặn thao tác nhạy cảm",
            stepIndex = 1,
            isDanger = true,
        )
        val annotations = listOf(dangerRing)
        val overlayShown = syncExternalOverlayIfNeeded(annotations)

        _state.update { prev ->
            prev.copy(
                phase = SkydivePhase.SAFETY_PAUSED,
                safetyAlert = reasonVi,
                safetyRequiresConfirm = requiresUserConfirm,
                annotations = annotations,
                overlayActive = overlayShown,
                statusHeadline = reasonVi,
            )
        }
        appendLog("[${safetyUs}us · An toàn] $reasonVi")
        speakNonBlocking(reasonVi)
    }

    private fun syncExternalOverlayIfNeeded(annotations: List<SkydiveAnnotation>): Boolean {
        ScreenAccessibility.instance.value ?: return false
        val pkg = currentObservedPackage
        val outsideVela = pkg != null && pkg != appContext.packageName
        if (!outsideVela) {
            overlayBridge.hide()
            return false
        }
        return overlayBridge.show(annotations) {
            triggerHumanTakeover("Đã dừng ngay từ nút nổi trên màn hình.")
        }
    }

    private fun stopMicInternal() {
        micSessionGen.incrementAndGet()
        micRunning.set(false)
        pendingWavBytes.set(null)
        micJob?.cancel()
        micJob = null
    }

    private fun speakNonBlocking(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val app = appContext as? MikaApp ?: return
        scope.launch(Dispatchers.Main.immediate) {
            runCatching { app.speak(clean) }
        }
    }

    private fun appendLog(entry: String) {
        _state.update { prev ->
            val updated = (listOf(entry) + prev.actionLog).take(MAX_LOG_ENTRIES)
            prev.copy(actionLog = updated)
        }
    }

    private fun isInActiveCall(): Boolean = runCatching {
        val am = appContext.getSystemService(AudioManager::class.java) ?: return@runCatching false
        val mode = am.mode
        mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
    }.getOrDefault(false)

    private fun observeAccessibilityScreen(service: ScreenAccessibility): ScreenObservation {
        val dm = service.resources.displayMetrics
        val areaW = dm.widthPixels.coerceAtLeast(360)
        val areaH = dm.heightPixels.coerceAtLeast(640)
        val w = areaW
        val h = areaH

        val windows = runCatching { service.windowsOn(Display.DEFAULT_DISPLAY) }.getOrDefault(emptyList())
        val topAppWindow = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .maxByOrNull { it.layer }
        val root = runCatching { topAppWindow?.root ?: service.rootInActiveWindow }.getOrNull()
        val pkg = runCatching { root?.packageName?.toString() }.getOrNull()
        val appLabel = resolveAppLabel(pkg)

        val targets = ArrayList<ObservedTarget>(MAX_OBSERVED_TARGETS)
        val texts = ArrayList<String>(MAX_OBSERVED_TEXTS)
        if (root != null) {
            collectInteractiveNodes(
                root = root,
                screenW = w,
                screenH = h,
                outTargets = targets,
                outTexts = texts,
            )
        }

        val finalTargets = if (targets.isNotEmpty()) targets else buildSyntheticTargets(w, h)
        val hash = computeTargetsHash(pkg, finalTargets)
        return ScreenObservation(
            packageName = pkg,
            appLabel = appLabel,
            width = w,
            height = h,
            targets = finalTargets,
            screenTexts = texts.ifEmpty { finalTargets.map { it.label } },
            treeHash = hash,
        )
    }

    private fun collectInteractiveNodes(
        root: AccessibilityNodeInfo,
        screenW: Int,
        screenH: Int,
        outTargets: MutableList<ObservedTarget>,
        outTexts: MutableList<String>,
    ) {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.addLast(root to 0)
        var visited = 0
        val rect = Rect()

        while (queue.isNotEmpty() && visited < MAX_TRAVERSAL_NODES && outTargets.size < MAX_OBSERVED_TARGETS) {
            val (node, depth) = queue.removeFirst()
            visited += 1

            runCatching {
                val rawLabel = (node.text ?: node.contentDescription ?: node.hintText)?.toString()?.trim().orEmpty()
                if (rawLabel.isNotEmpty() && outTexts.size < MAX_OBSERVED_TEXTS) {
                    outTexts.add(rawLabel)
                }
                val interactive = node.isClickable || node.isEditable || node.isCheckable || node.isFocusable
                if (interactive && rawLabel.isNotEmpty()) {
                    node.getBoundsInScreen(rect)
                    if (!rect.isEmpty && rect.width() >= 24 && rect.height() >= 24 &&
                        rect.right > 0 && rect.bottom > 0 && rect.left < screenW && rect.top < screenH
                    ) {
                        val clamped = SkydiveRect(rect.left, rect.top, rect.right, rect.bottom).clamp(screenW, screenH)
                        if (clamped.width >= 20 && clamped.height >= 20) {
                            outTargets.add(
                                ObservedTarget(
                                    label = rawLabel.take(42),
                                    asciiLabel = VietnameseNormalizer.stripDiacritics(rawLabel.lowercase(Locale.ROOT)),
                                    bounds = clamped,
                                    clickable = node.isClickable,
                                    editable = node.isEditable,
                                ),
                            )
                        }
                    }
                }
                if (depth < MAX_TREE_DEPTH) {
                    val childCount = node.childCount
                    for (i in 0 until childCount) {
                        node.getChild(i)?.let { child ->
                            queue.addLast(child to (depth + 1))
                        }
                    }
                }
            }
        }
    }

    private suspend fun performRealAccessibilityClick(
        service: ScreenAccessibility,
        queryVi: String,
        targetBounds: SkydiveRect,
    ): String? {
        val root = runCatching {
            service.windowsOn(Display.DEFAULT_DISPLAY)
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .maxByOrNull { it.layer }
                ?.root ?: service.rootInActiveWindow
        }.getOrNull() ?: return null

        val queryTokens = tokenizeAscii(queryVi)
        var bestNode: AccessibilityNodeInfo? = null
        var bestLabel = ""
        var bestScore = -1
        val rect = Rect()

        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.addLast(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_TRAVERSAL_NODES) {
            val (node, depth) = queue.removeFirst()
            visited += 1
            runCatching {
                val rawLabel = (node.text ?: node.contentDescription ?: node.hintText)?.toString()?.trim().orEmpty()
                if (rawLabel.isNotEmpty() && (node.isClickable || node.isCheckable || node.isFocusable)) {
                    val ascii = VietnameseNormalizer.stripDiacritics(rawLabel.lowercase(Locale.ROOT))
                    var score = queryTokens.count { token -> ascii.contains(token) } * 10
                    node.getBoundsInScreen(rect)
                    if (rect.centerX() == targetBounds.centerX && rect.centerY() == targetBounds.centerY) {
                        score += 5
                    }
                    if (score > bestScore && score > 0) {
                        bestScore = score
                        bestNode = node
                        bestLabel = rawLabel
                    }
                }
                if (depth < MAX_TREE_DEPTH) {
                    for (i in 0 until node.childCount) {
                        node.getChild(i)?.let { queue.addLast(it to (depth + 1)) }
                    }
                }
            }
        }

        val chosen = bestNode ?: return null
        val clickedViaNode = runCatching {
            var cursor: AccessibilityNodeInfo? = chosen
            var hops = 0
            while (cursor != null && !cursor.isClickable && hops < 3) {
                cursor = cursor.parent
                hops += 1
            }
            (cursor ?: chosen).performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }.getOrDefault(false)

        if (clickedViaNode) return bestLabel

        val nodeRect = Rect()
        val hasBounds = runCatching { chosen.getBoundsInScreen(nodeRect); !nodeRect.isEmpty }.getOrDefault(false)
        if (hasBounds) {
            val tapped = service.taps(
                Display.DEFAULT_DISPLAY,
                nodeRect.centerX().toFloat(),
                nodeRect.centerY().toFloat(),
                count = 1,
                holdMs = 45L,
                gapMs = 0L,
            )
            if (tapped) return bestLabel
        }
        return null
    }

    private fun resolveAppLabel(packageName: String?): String {
        if (packageName.isNullOrBlank()) return "Màn hình Vela"
        if (packageName == appContext.packageName) return "Màn hình Vela"
        appLabelCache[packageName]?.let { return it }
        val resolved = runCatching {
            val pm = appContext.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().trim().takeIf { it.isNotEmpty() }
        }.getOrNull() ?: packageName.substringAfterLast('.')
        appLabelCache[packageName] = resolved
        return resolved
    }

    private fun findBestObservedTarget(queryVi: String, targets: List<ObservedTarget>): ObservedTarget? {
        if (targets.isEmpty()) return null
        val tokens = tokenizeAscii(queryVi)
        if (tokens.isEmpty()) return null
        var best: ObservedTarget? = null
        var bestScore = 0
        for (target in targets) {
            var score = 0
            for (token in tokens) {
                if (target.asciiLabel.contains(token)) {
                    score += if (target.asciiLabel == token) 3 else 2
                }
            }
            if (score > bestScore) {
                bestScore = score
                best = target
            }
        }
        return best
    }

    private fun contextualTargetForReflex(intent: ReflexIntent, w: Int, h: Int): ObservedTarget {
        val (label, rect) = when (intent) {
            is ReflexIntent.SetTorch -> "Đèn pin" to SkydiveRect((w * 0.10f).roundToInt(), (h * 0.28f).roundToInt(), (w * 0.46f).roundToInt(), (h * 0.36f).roundToInt())
            is ReflexIntent.AdjustVolume -> "Âm lượng" to SkydiveRect((w * 0.54f).roundToInt(), (h * 0.28f).roundToInt(), (w * 0.90f).roundToInt(), (h * 0.36f).roundToInt())
            is ReflexIntent.OpenApp -> "Mở ${intent.rawTarget}" to SkydiveRect((w * 0.14f).roundToInt(), (h * 0.44f).roundToInt(), (w * 0.86f).roundToInt(), (h * 0.54f).roundToInt())
            is ReflexIntent.SetAlarm, is ReflexIntent.SetTimer, ReflexIntent.ShowAlarms ->
                "Báo thức & Hẹn giờ" to SkydiveRect((w * 0.12f).roundToInt(), (h * 0.58f).roundToInt(), (w * 0.88f).roundToInt(), (h * 0.67f).roundToInt())
            else -> "Tác vụ nhanh" to SkydiveRect((w * 0.18f).roundToInt(), (h * 0.36f).roundToInt(), (w * 0.82f).roundToInt(), (h * 0.46f).roundToInt())
        }
        return ObservedTarget(
            label = label,
            asciiLabel = VietnameseNormalizer.stripDiacritics(label.lowercase(Locale.ROOT)),
            bounds = rect.clamp(w, h),
            clickable = true,
            editable = false,
        )
    }

    private fun extractOpenAppQuery(commandVi: String): String? {
        val ascii = VietnameseNormalizer.analyze(commandVi).ascii
        val prefixes = listOf("mo ", "vao ", "chay ", "bat ")
        val match = prefixes.firstOrNull { ascii.startsWith(it) } ?: return null
        val rest = ascii.removePrefix(match).trim()
        return rest.takeIf { it.isNotEmpty() && !rest.contains(" ") }
    }

    private fun tokenizeAscii(text: String): List<String> {
        val ascii = VietnameseNormalizer.stripDiacritics(text.lowercase(Locale.ROOT))
        return ascii.split(NON_WORD_REGEX)
            .map { it.trim() }
            .filter { it.length >= 2 && it !in STOP_WORDS_ASCII }
    }

    private fun buildSyntheticTargets(w: Int, h: Int): List<ObservedTarget> {
        fun pct(l: Float, t: Float, r: Float, b: Float) = SkydiveRect(
            left = (w * l).roundToInt(),
            top = (h * t).roundToInt(),
            right = (w * r).roundToInt(),
            bottom = (h * b).roundToInt(),
        ).clamp(w, h)

        val entries = listOf(
            "Tìm kiếm & Hỏi nhanh" to pct(0.08f, 0.14f, 0.92f, 0.21f),
            "Tin nhắn Zalo" to pct(0.08f, 0.25f, 0.48f, 0.36f),
            "Mở Bản đồ" to pct(0.52f, 0.25f, 0.92f, 0.36f),
            "Đặt báo thức 07:00" to pct(0.08f, 0.40f, 0.48f, 0.50f),
            "Kiểm tra Pin & Mạng" to pct(0.52f, 0.40f, 0.92f, 0.50f),
            "Cài đặt Wi-Fi" to pct(0.08f, 0.54f, 0.48f, 0.63f),
            "Thanh toán & Ví" to pct(0.52f, 0.54f, 0.92f, 0.63f),
        )
        return entries.map { (label, rect) ->
            ObservedTarget(
                label = label,
                asciiLabel = VietnameseNormalizer.stripDiacritics(label.lowercase(Locale.ROOT)),
                bounds = rect,
                clickable = true,
                editable = false,
            )
        }
    }

    private fun readDisplayDimensions(): Pair<Int, Int> {
        val dm = appContext.resources.displayMetrics
        val w = dm.widthPixels.takeIf { it > 0 } ?: 1080
        val h = dm.heightPixels.takeIf { it > 0 } ?: 2400
        return w to h
    }

    private fun computeTargetsHash(pkg: String?, targets: List<ObservedTarget>): Long {
        var h = (pkg?.hashCode() ?: 0).toLong()
        for (t in targets) {
            h = h * 31L + t.label.hashCode()
            h = h * 31L + t.bounds.left
            h = h * 31L + t.bounds.top
            h = h * 31L + t.bounds.right
            h = h * 31L + t.bounds.bottom
        }
        return h
    }

    private fun downscaleAndRecycleSource(source: Bitmap, maxWidthPx: Int): Bitmap? {
        if (source.isRecycled || source.width <= 0 || source.height <= 0) {
            if (!source.isRecycled) runCatching { source.recycle() }
            return null
        }
        return try {
            runCatching {
                if (source.width <= maxWidthPx) {
                    source.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    val ratio = maxWidthPx.toFloat() / source.width.toFloat()
                    val targetH = (source.height * ratio).roundToInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(source, maxWidthPx, targetH, true)
                }
            }.getOrNull()
        } finally {
            if (!source.isRecycled) {
                runCatching { source.recycle() }
            }
        }
    }

    private suspend fun resolvePhoWhisperBaseUrl(): String {
        VnVoiceHostProber.lastReachableHost?.let { host ->
            val norm = VnVoiceHostProber.normalizeHost(host)
            if (norm.isNotEmpty()) return "$norm:8811/v1"
        }
        val catalogEndpoint = runCatching {
            val env = VoiceModelEnvironment.get(appContext)
            env.catalog.state.value.models
                .firstOrNull { it.serviceId == VN_VOICE_SERVICE && it.id == VN_STT_MODEL_ID }
                ?.stt?.endpoint
        }.getOrNull()?.trim()?.trimEnd('/')
        if (!catalogEndpoint.isNullOrBlank()) return catalogEndpoint

        val candidates = VnVoiceHostProber.candidates(BuildConfig.VN_VOICE_HOST)
        val winner = runCatching { VnVoiceHostProber.raceHosts(candidates) }.getOrNull()
        val host = winner ?: VnVoiceHostProber.EMULATOR_HOST
        return "${VnVoiceHostProber.normalizeHost(host)}:8811/v1"
    }

    private suspend fun postWavToPhoWhisper(baseUrl: String, wavBytes: ByteArray): String? = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val url = "$cleanBase/audio/transcriptions"
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "skydive.wav", wavBytes.toRequestBody("audio/wav".toMediaType()))
            .addFormDataPart("model", VN_STT_MODEL_ID)
            .addFormDataPart("language", "vi")
            .addFormDataPart("prompt", Transcriber.VIETNAMESE_PROMPT_HINT)
            .build()

        val reqBuilder = Request.Builder().url(url).post(body)
        val apiKey = BuildConfig.VN_VOICE_KEY.trim()
        if (apiKey.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        sttHttp.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val raw = resp.body?.string()?.trim().orEmpty()
            if (raw.isEmpty()) return@use null
            val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return@use null
            val text = (root["text"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            text.takeIf { it.isNotBlank() && !isNoiseTranscript(it) }
        }
    }

    private fun isNoiseTranscript(text: String): Boolean {
        val stripped = text.trim().lowercase(Locale.ROOT)
        return stripped.length <= 1 || stripped == "..." || stripped == "."
    }

    private fun initialUiState(): VelaSkydiveUiState {
        val (w, h) = readDisplayDimensions()
        val initialRing = SkydiveAnnotation.TargetRing(
            id = "ready-focus",
            bounds = SkydiveRect(
                left = (w * 0.08f).roundToInt(),
                top = (h * 0.14f).roundToInt(),
                right = (w * 0.92f).roundToInt(),
                bottom = (h * 0.21f).roundToInt(),
            ),
            label = "Vùng quan sát trực tiếp",
            stepIndex = 1,
            isDanger = false,
        )
        return VelaSkydiveUiState(
            annotations = listOf(initialRing),
            screenWidth = w,
            screenHeight = h,
        )
    }

    companion object {
        private const val ACTIVE_POLL_MS = 180L
        private const val PAUSED_POLL_MS = 450L
        private const val IDLE_POLL_MS = 900L
        private const val KEYFRAME_COOLDOWN_MS = 4_000L
        private const val PREVIEW_MAX_WIDTH_PX = 540

        private const val MIC_FRAME_MS = 100
        private const val ROLLING_CHUNK_MS = 2_400
        private const val PAUSE_FLUSH_FRAMES = 6
        private const val SPEECH_RMS_THRESHOLD = 0.008f

        private const val MAX_TRAVERSAL_NODES = 120
        private const val MAX_TREE_DEPTH = 16
        private const val MAX_OBSERVED_TARGETS = 24
        private const val MAX_OBSERVED_TEXTS = 40
        private const val MAX_LOG_ENTRIES = 30

        private val NON_WORD_REGEX = Regex("""[^a-z0-9]+""")
        private val STOP_WORDS_ASCII = setOf(
            "hay", "giup", "cho", "toi", "minh", "ban", "voi", "nhe", "nha", "di",
            "vao", "bam", "nhan", "cham", "cua", "nay", "kia", "cai",
        )

        @Volatile
        private var instance: VelaSkydiveController? = null

        fun get(context: Context): VelaSkydiveController =
            instance ?: synchronized(this) {
                instance ?: VelaSkydiveController(context.applicationContext ?: context).also {
                    instance = it
                }
            }
    }
}
