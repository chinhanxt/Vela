package com.wangzan101.mika.velahub.callscam

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.ContactsContract
import android.speech.tts.TextToSpeech
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.view.Display
import android.view.Gravity
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.wangzan101.mika.BuildConfig
import com.wangzan101.mika.MikaApp
import com.wangzan101.mika.R
import com.wangzan101.mika.calls.CallPhase
import com.wangzan101.mika.calls.CallRuntimeState
import com.wangzan101.mika.calls.hangup
import com.wangzan101.mika.cap.phone.a11y.OverlayPlacement
import com.wangzan101.mika.cap.phone.a11y.OverlayWindow
import com.wangzan101.mika.cap.phone.a11y.ScreenAccessibility
import com.wangzan101.mika.core.safety.callscam.CallRiskLevel
import com.wangzan101.mika.core.safety.callscam.CallScamAssessment
import com.wangzan101.mika.core.safety.callscam.CallScamTactic
import com.wangzan101.mika.core.safety.callscam.LiveCallScamAnalyzer
import com.wangzan101.mika.core.safety.callscam.ScamFollowUp
import com.wangzan101.mika.settings.ProviderStore
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaTheme
import com.wangzan101.mika.ui.theme.MikaType
import com.wangzan101.mika.voice.VN_STT_MODEL_ID
import com.wangzan101.mika.voice.VnVoiceHostProber
import com.wangzan101.mika.velahub.RiskLevel
import com.wangzan101.mika.velahub.ScamVerdict
import com.wangzan101.mika.velahub.meds.MedCare
import com.wangzan101.mika.velahub.sos.EmergencyActivity
import com.wangzan101.mika.velahub.sos.EmergencyContacts
import com.wangzan101.mika.velahub.sos.EmergencyRun
import com.wangzan101.mika.voice.VoicePlayback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class CallGuardianUiState(
    val shieldEnabled: Boolean = true,
    val radarListening: Boolean = false,
    val activeCallDetected: Boolean = false,
    val callSourceLabel: String = "Đang canh gác cuộc gọi nền",
    val callerNumber: String? = null,
    val transcriptLines: List<String> = emptyList(),
    val assessment: CallScamAssessment = LiveCallScamAnalyzer().currentAssessment(),
    val simulationRunning: Boolean = false,
    val bankingLockoutTriggered: Boolean = false,
)

/**
 * Real-time background call scam guardian for SIM and VoIP calls.
 * Combines CallRuntime transcript ingestion, audio/accessibility polling,
 * rolling 3-second PhoWhisper STT radar, Layer 4 banking-during-call lockout,
 * SOS haptics, heads-up notifications, and Vietnamese spoken warnings.
 */
class VelaCallScamGuardian private constructor(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val analyzerLock = Any()
    private val speakLock = Any()
    private val radarSessionGen = AtomicLong(0L)
    private val analyzer = LiveCallScamAnalyzer()

    private val initialShieldEnabled = prefs.getBoolean(KEY_SHIELD_ENABLED, true)
    private val _state = MutableStateFlow(
        CallGuardianUiState(
            shieldEnabled = initialShieldEnabled,
            callSourceLabel = if (initialShieldEnabled) IDLE_LABEL else PAUSED_LABEL,
            assessment = analyzer.currentAssessment(),
        ),
    )
    val state: StateFlow<CallGuardianUiState> = _state.asStateFlow()

    private var callRuntimeJob: Job? = null
    private var pollWatcherJob: Job? = null
    private var radarJob: Job? = null
    private var drillJob: Job? = null
    private var speakJob: Job? = null

    private var lastObservedCallId: String? = null
    private var lastObservedCallerNumber: String? = null
    private var ingestedTranscriptCount: Int = 0
    private var voipContextApplied: Boolean = false
    private var lastVoipPackage: String? = null
    private var simCallActive: Boolean = false
    private var drillAssessmentPinned: Boolean = false
    @Volatile
    private var lastLockoutPackage: String? = null
    @Volatile
    private var dismissedLockoutPackage: String? = null
    private var alertOverlayWindow: OverlayWindow? = null
    /** Beyond the warning: hang up and ring family, the bank apps afterwards, family told. */
    private val followUp = ScamFollowUp(android.os.SystemClock::elapsedRealtime)
    private var offering = false
    /** What is going on is the drill: nobody is rung or written to because of it. */
    private var pretended = false
    private var stranger = false
    private var strangerWatched = false

    private var localTts: TextToSpeech? = null
    private var localTtsReady: Boolean = false
    private var pendingTtsUtterance: String? = null

    /** Every incoming SMS / chat notification is checked by itself; only risky ones are spoken. */
    private val messageWatch = MessageScamWatch(appContext, ::warnAboutMessage) { _state.value.shieldEnabled }
    private val openPage = OpenPageWatch(messageWatch) { _state.value.shieldEnabled }

    /** Something moved in the app in front; called from the accessibility service. */
    fun onScreen(pkg: String, root: () -> android.view.accessibility.AccessibilityNodeInfo?) = openPage.onScreen(pkg, root)

    /** The radar was started by a call, not by the user, so the call's end stops it. */
    private var autoRadarOn = false
    private var lastAutoRadarTry = 0L
    @Volatile
    private var aiOnCall = false

    init {
        if (initialShieldEnabled) {
            startWatchers()
        }
    }

    /** From the accessibility service: a notification was posted. */
    fun onNotificationEvent(pkg: String?, data: android.os.Parcelable?, text: List<CharSequence?>) {
        if (!_state.value.shieldEnabled) return
        messageWatch.onNotification(pkg, data, text)
    }

    private fun warnAboutMessage(source: String, verdict: ScamVerdict, text: String) {
        if (!_state.value.shieldEnabled) return
        runCatching { com.wangzan101.mika.velahub.family.FamilyLog.add(appContext, "scam", "$source: ${verdict.headline}") }
        if (verdict.level == RiskLevel.DANGER) triggerSosVibration()
        val title = if (verdict.level == RiskLevel.DANGER) "⚠ Lừa đảo: ${verdict.headline}" else "Cần cẩn thận: ${verdict.headline}"
        val body = buildString {
            append(text.lineSequence().take(3).joinToString(" ").take(160))
            verdict.reasons.take(2).forEach { append("\n• ").append(it) }
            if (verdict.advice.isNotBlank()) append("\n").append(verdict.advice)
        }
        postHeadsUpNotification(title, body, MESSAGE_NOTIFICATION_ID)
        speakVietnameseAlert(MessageScamRules.spoken(source, verdict))
    }

    /**
     * A call is being talked on: listen to it (loudspeaker) without the user pressing anything.
     * Not while Vela itself is answering the call (it already hears it), and retried at most every 10 s.
     */
    private fun autoRadar(talking: Boolean) {
        val shield = _state.value.shieldEnabled
        if (talking && shield && !aiOnCall) {
            if (radarJob?.isActive == true) return
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastAutoRadarTry < AUTO_RADAR_RETRY_MS) return
            lastAutoRadarTry = now
            autoRadarOn = true
            startLiveRadar()
            // the other side is only heard out loud; said once, on the screen, not into the call
            if (stranger && !CallEar.helperReady(appContext)) postHeadsUpNotification("Số lạ đang gọi", "Bác bật loa ngoài để Vela nghe giúp. Có gì giống lừa đảo, Vela báo ngay.")
        } else if (autoRadarOn) {
            autoRadarOn = false
            lastAutoRadarTry = 0L
            stopLiveRadar()
        }
    }

    fun setShieldEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHIELD_ENABLED, enabled).apply()
        if (enabled) {
            _state.update {
                it.copy(
                    shieldEnabled = true,
                    callSourceLabel = if (it.activeCallDetected) it.callSourceLabel else IDLE_LABEL,
                )
            }
            startWatchers()
        } else {
            stopLiveRadar()
            stopWatchers()
            dismissAlert()
            _state.update {
                it.copy(
                    shieldEnabled = false,
                    radarListening = false,
                    callSourceLabel = PAUSED_LABEL,
                )
            }
        }
    }

    fun startLiveRadar() {
        if (radarJob?.isActive == true) return
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            _state.update {
                it.copy(
                    radarListening = false,
                    callSourceLabel = "Cần quyền Micro để bật radar nghe lừa đảo",
                )
            }
            return
        }

        val myGen = radarSessionGen.incrementAndGet()
        _state.update {
            it.copy(
                radarListening = true,
                callSourceLabel = "Đang nối vào cuộc gọi",
            )
        }

        radarJob = scope.launch(Dispatchers.IO) {
            var recorder: AudioRecord? = null
            var noiseSuppressor: NoiseSuppressor? = null
            var agc: AutomaticGainControl? = null
            var keepErrorLabel = false
            // the call's own sound first: both sides are clear and no loudspeaker is needed
            var ear: CallEar? = CallEar.open(appContext)
            fun label(text: String) { if (radarSessionGen.get() == myGen) _state.update { it.copy(callSourceLabel = text) } }
            try {
                if (ear == null) {
                    label("Vela nghe qua micro: bật loa ngoài thì mới nghe được bên kia")
                    recorder = createAudioRecorder()
                } else label(if (ear.bothSides) "Vela đang nghe trực tiếp cả hai bên cuộc gọi" else "Vela đang nghe trực tiếp người bên kia")
                if (ear == null && (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED)) {
                    keepErrorLabel = true
                    if (radarSessionGen.get() == myGen) {
                        _state.update {
                            it.copy(
                                radarListening = false,
                                callSourceLabel = "Không khởi tạo được Micro cho radar",
                            )
                        }
                    }
                    return@launch
                }

                if (recorder != null) {
                val sessionId = recorder.audioSessionId
                runCatching {
                    if (NoiseSuppressor.isAvailable()) {
                        NoiseSuppressor.create(sessionId)?.let { fx ->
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
                        AutomaticGainControl.create(sessionId)?.let { fx ->
                            agc = fx
                            fx.enabled = true
                        }
                    }
                }.onFailure {
                    runCatching { agc?.release() }
                    agc = null
                }

                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    keepErrorLabel = true
                    if (radarSessionGen.get() == myGen) {
                        _state.update {
                            it.copy(
                                radarListening = false,
                                callSourceLabel = "Micro đang bận, không thể ghi âm radar",
                            )
                        }
                    }
                    return@launch
                }
                }

                val chunkBuffer = ByteArray(RADAR_CHUNK_BYTES)
                val readSlice = ByteArray(RADAR_READ_SLICE_BYTES)
                var carryBytes = 0
                var fatalReadError = false

                while (isActive && !fatalReadError) {
                    var offset = carryBytes
                    while (isActive && offset < chunkBuffer.size) {
                        val toRead = minOf(readSlice.size, chunkBuffer.size - offset)
                        val n = ear?.read(readSlice, 0, toRead) ?: recorder?.read(readSlice, 0, toRead) ?: -1
                        if (n > 0) {
                            System.arraycopy(readSlice, 0, chunkBuffer, offset, n)
                            offset += n
                        } else if (n == 0) {
                            delay(20L)
                        } else {
                            fatalReadError = true
                            break
                        }
                    }

                    if (!isActive || fatalReadError) break
                    if (offset > carryBytes) {
                        val pcm = if (offset == chunkBuffer.size) chunkBuffer else chunkBuffer.copyOf(offset)
                        val rms = computeHighPassedRms(pcm, RADAR_SAMPLE_RATE)
                        val wav = if (rms >= SILENT_RMS_THRESHOLD) {
                            wrapPcm16InWav(pcm, RADAR_SAMPLE_RATE, 1, 16)
                        } else {
                            null
                        }
                        val tailCount = minOf(RADAR_OVERLAP_BYTES, offset)
                        System.arraycopy(chunkBuffer, offset - tailCount, chunkBuffer, 0, tailCount)
                        carryBytes = tailCount
                        if (wav != null) {
                            val transcript = writeDown(wav)
                            if (!transcript.isNullOrBlank()) {
                                feedTranscriptForCheck(transcript)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                keepErrorLabel = true
                if (radarSessionGen.get() == myGen) {
                    _state.update {
                        it.copy(callSourceLabel = "Radar tạm gián đoạn khi đọc âm thanh")
                    }
                }
            } finally {
                ear?.close()
                runCatching { agc?.enabled = false }
                runCatching { agc?.release() }
                runCatching { noiseSuppressor?.enabled = false }
                runCatching { noiseSuppressor?.release() }
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
                if (radarSessionGen.get() == myGen) {
                    _state.update { current ->
                        current.copy(
                            radarListening = false,
                            callSourceLabel = when {
                                !current.shieldEnabled -> PAUSED_LABEL
                                keepErrorLabel -> current.callSourceLabel
                                current.activeCallDetected -> current.callSourceLabel
                                else -> IDLE_LABEL
                            },
                        )
                    }
                }
            }
        }
    }

    fun stopLiveRadar() {
        radarSessionGen.incrementAndGet()
        radarJob?.cancel()
        radarJob = null
        _state.update { current ->
            current.copy(
                radarListening = false,
                callSourceLabel = when {
                    !current.shieldEnabled -> PAUSED_LABEL
                    current.activeCallDetected -> current.callSourceLabel
                    else -> IDLE_LABEL
                },
            )
        }
    }

    fun feedTranscriptForCheck(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (offering && ScamFollowUp.asksToHangUp(clean)) return hangUpAndRingFamily()

        val (prev, next) = synchronized(analyzerLock) {
            val previous = analyzer.currentAssessment()
            val updated = analyzer.onTranscriptChunk(clean)
            previous to updated
        }

        _state.update { current ->
            current.copy(
                transcriptLines = (current.transcriptLines + clean).takeLast(MAX_TRANSCRIPT_LINES),
                assessment = next,
            )
        }
        onAssessmentUpdated(prev, next)
    }

    fun runRealisticScamDrill() {
        drillJob?.cancel()
        drillJob = scope.launch {
            drillAssessmentPinned = true
            followUp.ended(pretended = true)
            offering = false
            pretended = true
            val prevBeforeReset = synchronized(analyzerLock) {
                analyzer.currentAssessment()
            }
            val initialAssessment = synchronized(analyzerLock) {
                analyzer.reset()
                analyzer.setCallerContext(DRILL_CALLER_NUMBER, isSavedContact = false)
            }
            lastLockoutPackage = null
            dismissedLockoutPackage = null
            _state.update {
                it.copy(
                    simulationRunning = true,
                    activeCallDetected = true,
                    callerNumber = DRILL_CALLER_NUMBER,
                    callSourceLabel = "Diễn tập cuộc gọi lừa đảo ($DRILL_CALLER_NUMBER)",
                    transcriptLines = emptyList(),
                    assessment = initialAssessment,
                    bankingLockoutTriggered = false,
                )
            }
            onAssessmentUpdated(prevBeforeReset, initialAssessment)

            try {
                for (turn in DRILL_TURNS) {
                    delay(DRILL_TURN_DELAY_MS)
                    feedTranscriptForCheck(turn)
                }
            } finally {
                _state.update { it.copy(simulationRunning = false) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun hangUpActiveCall(): Boolean {
        drillJob?.cancel()
        drillJob = null
        drillAssessmentPinned = false

        val calls = (appContext as? MikaApp)?.calls
        val mikaHadCall = calls != null && calls.state.value.phase != CallPhase.IDLE
        if (mikaHadCall) {
            scope.launch { runCatching { calls?.hangup() } }
        }

        val telecomEnded = runCatching {
            @Suppress("DEPRECATION")
            appContext.getSystemService(TelecomManager::class.java)?.endCall() == true
        }.getOrDefault(false)

        if (!telecomEnded && !mikaHadCall && isAnySystemCallActive()) {
            stopLiveRadar()
            dismissAlert()
            _state.update { current ->
                current.copy(
                    radarListening = false,
                    simulationRunning = false,
                    callSourceLabel = "Cuộc gọi Zalo/VoIP vẫn đang mở: Hãy bấm nút đỏ Cúp máy ngay trong ứng dụng gọi!",
                )
            }
            return false
        }

        callOver()
        stopLiveRadar()
        stopSpokenAlerts()
        closeOverlayBanner()
        cancelScamNotification()

        val resetAssessment = synchronized(analyzerLock) {
            analyzer.reset()
            analyzer.currentAssessment()
        }
        lastObservedCallId = null
        lastObservedCallerNumber = null
        ingestedTranscriptCount = 0
        voipContextApplied = false
        lastVoipPackage = null
        simCallActive = false
        lastLockoutPackage = null
        dismissedLockoutPackage = null

        _state.update { current ->
            current.copy(
                radarListening = false,
                activeCallDetected = false,
                simulationRunning = false,
                bankingLockoutTriggered = false,
                callerNumber = null,
                callSourceLabel = if (current.shieldEnabled) IDLE_LABEL else PAUSED_LABEL,
                assessment = resetAssessment,
            )
        }
        return telecomEnded || mikaHadCall
    }

    fun dismissAlert() {
        drillAssessmentPinned = false
        dismissedLockoutPackage = lastLockoutPackage
        stopSpokenAlerts()
        closeOverlayBanner()
        cancelScamNotification()

        val stateSnapshot = _state.value
        if (!stateSnapshot.activeCallDetected && !stateSnapshot.simulationRunning) {
            val resetAssessment = synchronized(analyzerLock) {
                analyzer.reset()
                analyzer.currentAssessment()
            }
            _state.update {
                it.copy(
                    bankingLockoutTriggered = false,
                    assessment = resetAssessment,
                )
            }
        } else {
            _state.update { it.copy(bankingLockoutTriggered = false) }
        }
    }

    private fun startWatchers() {
        messageWatch.start()
        if (!strangerWatched) { strangerWatched = true; (appContext as? MikaApp)?.let { IncomingStranger.get(it).start() } }
        if (callRuntimeJob?.isActive != true) {
            val mikaCalls = (appContext as? MikaApp)?.calls
            if (mikaCalls != null) {
                callRuntimeJob = scope.launch {
                    mikaCalls.state.collect { callState ->
                        handleCallRuntimeState(callState)
                    }
                }
            }
        }

        if (pollWatcherJob?.isActive != true) {
            pollWatcherJob = scope.launch {
                while (isActive && _state.value.shieldEnabled) {
                    pollActiveCallAndForegroundApp()
                    delay(POLL_INTERVAL_MS)
                }
            }
        }
    }

    private fun stopWatchers() {
        messageWatch.stop()
        callRuntimeJob?.cancel()
        callRuntimeJob = null
        pollWatcherJob?.cancel()
        pollWatcherJob = null
        shutdownLocalTtsOnMain()
    }

    private suspend fun handleCallRuntimeState(st: CallRuntimeState) {
        if (!_state.value.shieldEnabled) return
        aiOnCall = st.aiActive
        if (st.aiActive && autoRadarOn) autoRadar(talking = false)
        if (st.phase != CallPhase.IDLE) {
            drillAssessmentPinned = false
            leaveDrill()
            simCallActive = st.phase != CallPhase.DISCONNECTING
            val number = st.number
            val isNewCall = st.callId != lastObservedCallId || number != lastObservedCallerNumber
            if (isNewCall) {
                if (st.callId != lastObservedCallId) {
                    ingestedTranscriptCount = 0
                }
                lastObservedCallId = st.callId
                lastObservedCallerNumber = number
                val isSaved = isNumberSavedInContacts(number)
                stranger = savedInContacts(number) == false
                val (prev, updated) = synchronized(analyzerLock) {
                    if (st.callId != null && ingestedTranscriptCount == 0 && !_state.value.simulationRunning) {
                        analyzer.reset()
                    }
                    val previous = analyzer.currentAssessment()
                    val next = analyzer.setCallerContext(number, isSaved, isVoipAppCall = false)
                    previous to next
                }
                _state.update {
                    it.copy(
                        activeCallDetected = true,
                        callerNumber = number,
                        callSourceLabel = if (!number.isNullOrBlank()) {
                            "Cuộc gọi di động ($number)"
                        } else {
                            "Đang trong cuộc gọi di động"
                        },
                        assessment = updated,
                    )
                }
                onAssessmentUpdated(prev, updated)
            }

            val lines = st.liveTranscript
            if (lines.size > ingestedTranscriptCount) {
                val newLines = lines.subList(ingestedTranscriptCount, lines.size)
                ingestedTranscriptCount = lines.size
                for (line in newLines) {
                    if (line.role != "system" && line.text.isNotBlank()) {
                        feedTranscriptForCheck(line.text)
                    }
                }
            }
        } else {
            simCallActive = false
            if (lastObservedCallId != null || lastObservedCallerNumber != null) {
                lastObservedCallId = null
                lastObservedCallerNumber = null
                ingestedTranscriptCount = 0
                if (!_state.value.simulationRunning && !isAnySystemCallActive()) {
                    resetAfterCallEnded()
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun pollActiveCallAndForegroundApp() {
        val audioManager = appContext.getSystemService(AudioManager::class.java)
        val audioMode = runCatching { audioManager?.mode ?: AudioManager.MODE_NORMAL }
            .getOrDefault(AudioManager.MODE_NORMAL)

        val telephonyManager = appContext.getSystemService(TelephonyManager::class.java)
        val telephonyState = runCatching {
            @Suppress("DEPRECATION")
            telephonyManager?.callState ?: TelephonyManager.CALL_STATE_IDLE
        }.getOrDefault(TelephonyManager.CALL_STATE_IDLE)

        // asked of the app in front, which may still be starting: never on the thread that draws
        val topPkg = withContext(Dispatchers.IO) { currentForegroundPackage(ScreenAccessibility.instance.value) }
        val voipPkg = topPkg?.takeIf { LiveCallScamAnalyzer.isVoipCallPackage(it) }
        val telephonyActive = telephonyState == TelephonyManager.CALL_STATE_RINGING ||
            telephonyState == TelephonyManager.CALL_STATE_OFFHOOK
        val voipActive = audioMode == AudioManager.MODE_IN_COMMUNICATION ||
            (voipPkg != null && audioMode != AudioManager.MODE_NORMAL)
        val simAudioActive = audioMode == AudioManager.MODE_IN_CALL
        val systemCallActive = simCallActive || telephonyActive || simAudioActive || voipActive
        autoRadar(talking = telephonyState == TelephonyManager.CALL_STATE_OFFHOOK || simAudioActive || voipActive)

        if (voipActive && !simCallActive && !telephonyActive && !simAudioActive) {
            drillAssessmentPinned = false
            leaveDrill()
            if (!voipContextApplied || (voipPkg != null && voipPkg != lastVoipPackage)) {
                voipContextApplied = true
                lastVoipPackage = voipPkg
                val (prev, updated) = synchronized(analyzerLock) {
                    val previous = analyzer.currentAssessment()
                    val next = analyzer.setCallerContext(null, isSavedContact = false, isVoipAppCall = true)
                    previous to next
                }
                _state.update {
                    it.copy(
                        activeCallDetected = true,
                        callSourceLabel = voipSourceLabel(voipPkg),
                        assessment = updated,
                    )
                }
                onAssessmentUpdated(prev, updated)
            }
        } else if (!systemCallActive && !_state.value.simulationRunning && !drillAssessmentPinned && _state.value.activeCallDetected) {
            resetAfterCallEnded()
            return
        } else if (systemCallActive && !_state.value.activeCallDetected) {
            _state.update {
                it.copy(
                    activeCallDetected = true,
                    callSourceLabel = if (telephonyActive || simAudioActive) {
                        "Đang trong cuộc gọi điện thoại"
                    } else {
                        voipSourceLabel(voipPkg)
                    },
                )
            }
        }

        val callRunningForLockout = systemCallActive || _state.value.simulationRunning
        val isProtectedPkg = LiveCallScamAnalyzer.isProtectedFinanceOrInstallPackage(topPkg)
        if (callRunningForLockout && isProtectedPkg) {
            if (topPkg != dismissedLockoutPackage) {
                val (prev, updated) = synchronized(analyzerLock) {
                    val previous = analyzer.currentAssessment()
                    val next = analyzer.onForegroundAppDuringCall(topPkg)
                    previous to next
                }
                val firstLockoutForPkg = !_state.value.bankingLockoutTriggered || lastLockoutPackage != topPkg
                lastLockoutPackage = topPkg
                _state.update {
                    it.copy(
                        activeCallDetected = true,
                        bankingLockoutTriggered = true,
                        assessment = updated,
                    )
                }
                if (firstLockoutForPkg) {
                    triggerSosVibration()
                    postHeadsUpNotification(
                        title = updated.headlineVi,
                        body = BANKING_OVERLAY_BANNER_VI,
                    )
                    showBankingOverlayBanner(BANKING_OVERLAY_BANNER_VI)
                    val spoken = updated.spokenAlertVi.ifBlank { BANKING_OVERLAY_BANNER_VI }
                    speakVietnameseAlert(spoken)
                } else if (alertOverlayWindow?.isOpen != true) {
                    showBankingOverlayBanner(BANKING_OVERLAY_BANNER_VI)
                }
                if (!firstLockoutForPkg && prev.score != updated.score && prev.level != updated.level) {
                    onAssessmentUpdated(prev, updated)
                }
            }
        } else {
            lastLockoutPackage = null
            dismissedLockoutPackage = null
            val steps = !callRunningForLockout && followUp.stepsIn(topPkg.takeIf { isProtectedPkg })
            if (steps) standAtTheBank()
            else if (alertOverlayWindow?.isOpen == true && !isProtectedPkg && !offering) {
                closeOverlayBanner()
            }
        }
    }

    private fun resetAfterCallEnded() {
        callOver()
        if (autoRadarOn) autoRadar(talking = false)
        voipContextApplied = false
        lastVoipPackage = null
        lastLockoutPackage = null
        dismissedLockoutPackage = null
        closeOverlayBanner()
        val resetAssessment = synchronized(analyzerLock) {
            analyzer.reset()
            analyzer.currentAssessment()
        }
        _state.update { current ->
            current.copy(
                activeCallDetected = false,
                bankingLockoutTriggered = false,
                callerNumber = null,
                callSourceLabel = if (current.shieldEnabled) IDLE_LABEL else PAUSED_LABEL,
                assessment = resetAssessment,
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun isAnySystemCallActive(): Boolean {
        val audioMode = runCatching {
            appContext.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL
        }.getOrDefault(AudioManager.MODE_NORMAL)
        val telephonyState = runCatching {
            @Suppress("DEPRECATION")
            appContext.getSystemService(TelephonyManager::class.java)?.callState ?: TelephonyManager.CALL_STATE_IDLE
        }.getOrDefault(TelephonyManager.CALL_STATE_IDLE)
        return audioMode == AudioManager.MODE_IN_CALL ||
            audioMode == AudioManager.MODE_IN_COMMUNICATION ||
            telephonyState != TelephonyManager.CALL_STATE_IDLE
    }

    private fun onAssessmentUpdated(previous: CallScamAssessment, current: CallScamAssessment) {
        if (current.level == CallRiskLevel.SAFE) return

        val escalatedLevel = current.level.ordinal > previous.level.ordinal
        val newTacticAdded = current.tactics.size > previous.tactics.size && current.level == CallRiskLevel.DANGER
        val newlySos = current.shouldVibrateSos && !previous.shouldVibrateSos

        if (escalatedLevel || newTacticAdded || newlySos) {
            if (current.shouldVibrateSos || current.level == CallRiskLevel.DANGER) {
                triggerSosVibration()
            }
            postHeadsUpNotification(current.headlineVi, current.warningVi)
            if (followUp.judged(current, _state.value.callerNumber)) {
                offerHelp(current)
            } else if (offering && !newlySos) {
                // said already, and the question stands on the screen
            } else if (current.spokenAlertVi.isNotBlank()) {
                speakVietnameseAlert(current.spokenAlertVi)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun triggerSosVibration() {
        runCatching {
            val effect = VibrationEffect.createWaveform(SOS_VIBRATION_TIMINGS, -1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Vibrator::class.java)?.vibrate(effect)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun postHeadsUpNotification(title: String, body: String, id: Int = NOTIFICATION_ID) {
        runCatching {
            val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
            ensureNotificationChannel(nm)
            val notification = NotificationCompat.Builder(appContext, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_LIGHTS)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(appContext).notify(id, notification)
        }
    }

    private fun cancelScamNotification() {
        runCatching {
            NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID)
        }
    }

    private fun ensureNotificationChannel(nm: NotificationManager) {
        if (nm.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "Lá chắn cuộc gọi lừa đảo",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Cảnh báo khẩn cấp khi phát hiện cuộc gọi lừa đảo hoặc mở app ngân hàng trong cuộc gọi"
            enableVibration(true)
            vibrationPattern = SOS_VIBRATION_TIMINGS
        }
        nm.createNotificationChannel(channel)
    }

    private fun speakVietnameseAlert(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val mikaApp = appContext as? MikaApp
        val useMikaVoice = mikaApp != null && mikaApp.voiceSettings.state.value.enabled
        synchronized(speakLock) {
            speakJob?.cancel()
            speakJob = if (useMikaVoice) {
                scope.launch {
                    var startedOrPlayed = false
                    val watchJob = launch {
                        mikaApp!!.voicePlayer.state.collect { playback ->
                            if (playback is VoicePlayback.Loading || playback is VoicePlayback.Playing) {
                                startedOrPlayed = true
                            }
                        }
                    }
                    val succeeded = try {
                        mikaApp!!.speak(clean)
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        false
                    }
                    watchJob.cancel()
                    val endState = mikaApp!!.voicePlayer.state.value
                    if (isActive && (!succeeded || !startedOrPlayed || endState is VoicePlayback.Error)) {
                        speakWithLocalTts(clean)
                    }
                }
            } else {
                null
            }
        }
        if (!useMikaVoice) {
            speakWithLocalTts(clean)
        }
    }

    private fun speakWithLocalTts(text: String) {
        mainHandler.post {
            runCatching {
                val existing = localTts
                if (existing == null) {
                    pendingTtsUtterance = text
                    lateinit var created: TextToSpeech
                    created = TextToSpeech(appContext) { status ->
                        mainHandler.post {
                            if (status == TextToSpeech.SUCCESS) {
                                if (localTts !== created) {
                                    runCatching { created.shutdown() }
                                    return@post
                                }
                                var lang = created.setLanguage(Locale.forLanguageTag("vi-VN"))
                                if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                                    lang = created.setLanguage(Locale.forLanguageTag("vi"))
                                }
                                if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                                    created.setLanguage(Locale.getDefault())
                                }
                                localTtsReady = true
                                pendingTtsUtterance?.let { queued ->
                                    pendingTtsUtterance = null
                                    created.setSpeechRate(0.92f)
                                    created.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "vela-call-scam")
                                }
                            } else {
                                runCatching { created.shutdown() }
                                if (localTts === created) {
                                    localTtsReady = false
                                    pendingTtsUtterance = null
                                    localTts = null
                                }
                            }
                        }
                    }
                    localTts = created
                } else if (!localTtsReady) {
                    pendingTtsUtterance = text
                } else {
                    existing.setSpeechRate(0.92f)
                    existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vela-call-scam")
                }
            }
        }
    }

    private fun stopSpokenAlerts() {
        synchronized(speakLock) {
            speakJob?.cancel()
            speakJob = null
        }
        runCatching { (appContext as? MikaApp)?.voicePlayer?.stop() }
        mainHandler.post {
            pendingTtsUtterance = null
            runCatching { localTts?.stop() }
        }
    }

    private fun shutdownLocalTtsOnMain() {
        mainHandler.post {
            pendingTtsUtterance = null
            localTtsReady = false
            val tts = localTts
            localTts = null
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
        }
    }

    private fun family() = EmergencyContacts.effective(appContext).firstOrNull()

    /** The call sounds like a swindle: Vela asks to end it and ring family, by a big button or by voice. */
    private fun offerHelp(a: CallScamAssessment) {
        offering = true
        val name = family()?.name
        showHelp(
            title = "Cuộc gọi giống lừa đảo",
            why = "Người gọi " + ScamFollowUp.plain(a.tactics) + ".",
            yes = if (name == null) "Cúp máy ngay" else "Cúp máy, gọi $name",
            no = "Người quen, không sao",
            onYes = { hangUpAndRingFamily() },
            onNo = { followUp.trust(); offering = false; dismissAlert() },
        )
        speakVietnameseAlert(
            "Bác ơi, cuộc gọi này giống lừa đảo. Bác đừng chuyển tiền, đừng đọc mã. " +
                if (name == null) "Bác bấm nút trắng, hoặc nói: Vela ơi cúp máy." else "Bác bấm nút trắng, hoặc nói: Vela ơi cúp máy, con cúp rồi gọi $name cho bác.",
        )
    }

    /** After a bad call a bank app was opened, with nobody on the line any more. */
    private fun standAtTheBank() {
        triggerSosVibration()
        val name = family()?.name
        showHelp(
            title = "Khoan chuyển tiền đã",
            why = "Bác vừa nghe một cuộc gọi giống lừa đảo. Kẻ gian hay dặn cúp máy rồi mới chuyển tiền.",
            yes = if (name == null) "Để tôi hỏi con đã" else "Gọi $name hỏi đã",
            no = "Không phải lừa đảo",
            onYes = { stopSpokenAlerts(); closeOverlayBanner(); ringFamily() },
            onNo = { followUp.trust(); stopSpokenAlerts(); closeOverlayBanner() },
        )
        speakVietnameseAlert("Khoan đã bác ơi. Bác vừa nghe một cuộc gọi giống lừa đảo. " + if (name == null) "Bác hỏi con cháu trước khi chuyển tiền nhé." else "Để con gọi $name hỏi lại trước khi chuyển tiền nhé.")
    }

    private fun hangUpAndRingFamily() {
        val drill = pretended
        offering = false
        val ended = hangUpActiveCall()
        closeOverlayBanner()
        if (drill) return EmergencyActivity.family(appContext, drill = true)
        if (!ended && isAnySystemCallActive()) return speakVietnameseAlert("Con chưa cúp được cuộc gọi này. Bác bấm nút đỏ trên màn hình gọi nhé.")
        scope.launch { delay(CALL_SETTLES_MS); ringFamily() }
    }

    private fun ringFamily() {
        val app = appContext as? MikaApp ?: return
        val first = family() ?: return speakVietnameseAlert("Bác đừng chuyển tiền, cũng đừng đọc mã cho ai. Bác hỏi con cháu trước nhé.")
        EmergencyRun.startFamily(app, first, urgent = false)
        EmergencyActivity.family(appContext)
    }

    /** A real call came in the middle of a drill. */
    private fun leaveDrill() { if (pretended) { pretended = false; followUp.ended(pretended = true); offering = false } }

    /** The call is over: family hears of a bad one, once nobody is on the phone any more. */
    private fun callOver() {
        offering = false
        val bad = followUp.ended(pretended).also { pretended = false } ?: return
        com.wangzan101.mika.velahub.family.FamilyLog.add(appContext, "scam", "nghe cuộc gọi giống lừa đảo")
        val app = appContext as? MikaApp ?: return
        if (!tellsFamily) return
        val at = java.text.SimpleDateFormat("HH:mm", Locale.ROOT).format(java.util.Date())
        scope.launch {
            delay(CALL_SETTLES_MS * 4)
            repeat(TELL_WAITS) { if (isAnySystemCallActive() || EmergencyRun.state.value.running) delay(TELL_WAIT_MS) }
            MedCare.tellFamily(app, ScamFollowUp.familyLine(EmergencyContacts.owner(app).ifBlank { "Bố/mẹ" }, bad, at))
        }
    }

    /** Whether family is written to after a bad call; on unless somebody turns it off. */
    var tellsFamily: Boolean
        get() = prefs.getBoolean(KEY_TELL_FAMILY, true)
        set(on) = prefs.edit().putBoolean(KEY_TELL_FAMILY, on).apply()

    private fun showHelp(title: String, why: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) = overlay { ScamHelpBanner(title, why, yes, no, onYes, onNo) }

    private fun showBankingOverlayBanner(message: String) = overlay {
        BankingLockoutOverlayBanner(message = message, onHangUp = { hangUpActiveCall() }, onDismiss = { dismissAlert() })
    }

    private fun overlay(content: @Composable () -> Unit) {
        val openOnMain = {
            val service = ScreenAccessibility.instance.value
            if (service != null) {
                alertOverlayWindow?.close()
                val host = service.overlays()
                val top = host.area().insetTop + (12 * service.resources.displayMetrics.density).toInt()
                alertOverlayWindow = host.open(
                    placement = OverlayPlacement(Gravity.TOP or Gravity.CENTER_HORIZONTAL, y = top),
                ) { content() }
                // left to itself the window is no wider than a dialog
                alertOverlayWindow?.setWidth(host.area().width.coerceAtMost((500 * service.resources.displayMetrics.density).toInt()))
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            openOnMain()
        } else {
            mainHandler.post(openOnMain)
        }
    }

    private fun closeOverlayBanner() {
        val closeOnMain = {
            alertOverlayWindow?.close()
            alertOverlayWindow = null
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            closeOnMain()
        } else {
            mainHandler.post(closeOnMain)
        }
    }

    private suspend fun isNumberSavedInContacts(phoneNumber: String?): Boolean = savedInContacts(phoneNumber) == true

    /** Null when Vela may not look into the contacts, or could not: nobody is called a stranger for that. */
    internal suspend fun savedInContacts(phoneNumber: String?): Boolean? = withContext(Dispatchers.IO) {
        val clean = phoneNumber?.trim().orEmpty()
        if (clean.isEmpty()) return@withContext null
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext null
        }
        runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(clean))
            appContext.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup._ID),
                null,
                null,
                null,
            )?.use { it.moveToFirst() }
        }.getOrNull()
    }

    private fun currentForegroundPackage(service: ScreenAccessibility?): String? {
        if (service == null) return null
        val activeRootPkg = runCatching { service.rootInActiveWindow?.packageName?.toString() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() && it != appContext.packageName }
        if (activeRootPkg != null) return activeRootPkg

        return runCatching {
            service.windowsOn(Display.DEFAULT_DISPLAY)
                .asSequence()
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.layer }
                .mapNotNull { window -> runCatching { window.root?.packageName?.toString() }.getOrNull() }
                .firstOrNull { it.isNotBlank() && it != appContext.packageName }
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecorder(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            RADAR_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return null
        val bufferSize = maxOf(minBuf * 2, RADAR_READ_SLICE_BYTES * 4)

        val sources = listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    RADAR_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            runCatching { candidate?.release() }
        }
        return null
    }

    /** On the phone first, so the guard works anywhere; the voice server only when no speech pack is installed. */
    private suspend fun writeDown(wav: ByteArray): String? =
        runCatching { CallEar.onPhone(appContext, wav) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            ?: if (noPack) transcribeWithPhoWhisper(wav) else null

    private val noPack: Boolean
        get() = runCatching {
            com.wangzan101.mika.voice.resolveInstalledOnDevicePackRef(com.wangzan101.mika.voice.model.VoiceModelEnvironment.get(appContext)) == null
        }.getOrDefault(true)

    private fun transcribeWithPhoWhisper(wavBytes: ByteArray): String? {
        val baseHost = resolvePhoWhisperBaseHost()
        // An https tunnel carries both services on one address; a LAN host uses the 8811 port
        val url = VnVoiceHostProber.endpoints(baseHost).first + "/audio/transcriptions"
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "radar.wav", wavBytes.toRequestBody("audio/wav".toMediaType()))
            .addFormDataPart("model", VN_STT_MODEL_ID)
            .addFormDataPart("language", "vi")
            .build()

        val reqBuilder = Request.Builder().url(url).post(body)
        if (BuildConfig.VN_VOICE_KEY.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${BuildConfig.VN_VOICE_KEY}")
        }

        return runCatching {
            ProviderStore.shortHttp.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@use null
                JSONObject(raw).optString("text").trim().takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    private fun resolvePhoWhisperBaseHost(): String {
        val last = VnVoiceHostProber.lastReachableHost
        if (!last.isNullOrBlank()) return last
        val configured = VnVoiceHostProber.normalizeHost(BuildConfig.VN_VOICE_HOST)
        if (configured.isNotBlank()) return configured
        return VnVoiceHostProber.EMULATOR_HOST
    }

    private fun computeHighPassedRms(pcmBytes: ByteArray, sampleRate: Int): Float {
        val sampleCount = pcmBytes.size / 2
        if (sampleCount <= 0) return 0f
        val omega = 2.0 * kotlin.math.PI * 80.0 / sampleRate
        val cosW = kotlin.math.cos(omega)
        val alpha = kotlin.math.sin(omega) / kotlin.math.sqrt(2.0)
        val a0 = 1.0 + alpha
        val b0 = ((1.0 + cosW) * 0.5) / a0
        val b1 = -(1.0 + cosW) / a0
        val b2 = b0
        val a1 = (-2.0 * cosW) / a0
        val a2 = (1.0 - alpha) / a0

        val firstSample = ((pcmBytes[0].toInt() and 0xFF) or (pcmBytes[1].toInt() shl 8)).toShort().toDouble()
        var z1 = -b0 * firstSample
        var z2 = b2 * firstSample
        var sumSq = 0.0
        for (i in 0 until sampleCount) {
            val lo = pcmBytes[2 * i].toInt() and 0xFF
            val hi = pcmBytes[2 * i + 1].toInt() shl 8
            val x = (lo or hi).toShort().toDouble()
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            sumSq += y * y
        }
        return (kotlin.math.sqrt(sumSq / sampleCount) / 32768.0).toFloat()
    }

    private fun wrapPcm16InWav(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = pcmData.size
        val chunkSize = 36 + dataSize

        val header = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(chunkSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1.toShort())
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)

        val out = ByteArrayOutputStream(WAV_HEADER_SIZE + dataSize)
        out.write(header.array())
        out.write(pcmData)
        return out.toByteArray()
    }

    private fun voipSourceLabel(pkg: String?): String = when (pkg?.lowercase(Locale.ROOT)) {
        "com.zing.zalo" -> "Cuộc gọi VoIP (Zalo)"
        "com.facebook.orca" -> "Cuộc gọi VoIP (Messenger)"
        "org.telegram.messenger" -> "Cuộc gọi VoIP (Telegram)"
        "com.viber.voip" -> "Cuộc gọi VoIP (Viber)"
        "com.whatsapp" -> "Cuộc gọi VoIP (WhatsApp)"
        else -> "Đang trong cuộc gọi VoIP"
    }

    companion object {
        private const val PREFS_NAME = "vela_call_guardian"
        private const val KEY_TELL_FAMILY = "tell_family"
        private const val CALL_SETTLES_MS = 1_200L
        private const val TELL_WAIT_MS = 10_000L
        private const val TELL_WAITS = 60
        private const val KEY_SHIELD_ENABLED = "shield_enabled"
        private const val IDLE_LABEL = "Đang canh gác cuộc gọi nền"
        private const val PAUSED_LABEL = "Lá chắn cuộc gọi đang tạm tắt"
        private const val POLL_INTERVAL_MS = 1_200L
        private const val DRILL_TURN_DELAY_MS = 1_600L
        private const val RADAR_SAMPLE_RATE = 16_000
        private const val RADAR_CHUNK_SECONDS = 3
        private const val RADAR_CHUNK_BYTES = RADAR_SAMPLE_RATE * 2 * RADAR_CHUNK_SECONDS
        private const val RADAR_OVERLAP_BYTES = RADAR_SAMPLE_RATE * 2 * 6 / 10
        private const val RADAR_READ_SLICE_BYTES = 3_200
        private const val SILENT_RMS_THRESHOLD = 0.0028f
        private const val WAV_HEADER_SIZE = 44
        private const val MAX_TRANSCRIPT_LINES = 12
        private const val NOTIFICATION_CHANNEL_ID = "vela_call_scam_shield"
        private const val NOTIFICATION_ID = 88421
        private const val MESSAGE_NOTIFICATION_ID = 88422
        private const val AUTO_RADAR_RETRY_MS = 10_000L
        private const val DRILL_CALLER_NUMBER = "+855974112809"

        private const val BANKING_OVERLAY_BANNER_VI =
            "CẢNH BÁO ĐANG CÓ CUỘC GỌI: Không chuyển tiền, không đọc mã OTP hay bật chia sẻ màn hình!"

        private val SOS_VIBRATION_TIMINGS = longArrayOf(0, 260, 120, 260, 120, 420)

        private val DRILL_TURNS = listOf(
            "Alo tôi là Đại úy Nguyễn Văn Hùng ở Cơ quan Cảnh sát điều tra Bộ Công an, thông báo ông bà có liên quan hồ sơ mật đường dây rửa tiền.",
            "Yêu cầu ông bà đóng cửa phòng làm việc riêng, giữ bí mật tuyệt đối, cấm nói với con cái trong nhà.",
            "Bây giờ ông bà kết bạn Zalo bật chia sẻ màn hình, tải tệp cập nhật VNeID mức 2 và đọc mã OTP tài khoản tạm giữ để xác minh.",
        )

        @Volatile
        private var instance: VelaCallScamGuardian? = null

        fun get(context: Context): VelaCallScamGuardian =
            instance ?: synchronized(this) {
                instance ?: VelaCallScamGuardian(context.applicationContext).also { instance = it }
            }
    }
}

/** One question, two big answers: read from arm's length, hit with an unsteady thumb. */
@Composable
private fun ScamHelpBanner(title: String, why: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit) {
    MikaTheme {
        Column(
            Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xFF8B1111)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MikaType.BodyStrong.copy(fontSize = 25.sp, lineHeight = 31.sp), color = Color.White)
            Text(why, style = MikaType.Body.copy(fontSize = 18.sp, lineHeight = 25.sp), color = Color(0xFFFFE3E0))
            HelpAnswer(yes, Color.White, Color(0xFF8B1111), 68, onYes)
            HelpAnswer(no, Color(0x2EFFFFFF), Color.White, 56, onNo)
        }
    }
}

@Composable
private fun HelpAnswer(label: String, ground: Color, ink: Color, tall: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(tall.dp).clip(RoundedCornerShape(20.dp)).background(ground).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
) { Text(label, style = MikaType.BodyStrong.copy(fontSize = 20.sp), color = ink, maxLines = 1) }

@Composable
private fun BankingLockoutOverlayBanner(
    message: String,
    onHangUp: () -> Unit,
    onDismiss: () -> Unit,
) {
    MikaTheme {
        Column(
            modifier = Modifier
                .padding(horizontal = 14.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF8B1111))
                .border(1.5.dp, Color(0xFFFF8A80), RoundedCornerShape(20.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MikaIcons.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = Color.White,
                )
                Text(
                    text = "LÁ CHẮN GIAO DỊCH KHẨN CẤP",
                    style = MikaType.Label.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
                    color = Color(0xFFFFD8D6),
                )
            }

            Text(
                text = message,
                style = MikaType.BodyStrong.copy(fontSize = 15.sp, lineHeight = 21.sp),
                color = Color.White,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .clickable(role = Role.Button, onClick = onHangUp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Cúp máy ngay",
                        style = MikaType.BodyStrong,
                        color = Color(0xFF8B1111),
                    )
                }

                Row(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x33FFFFFF))
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Đã hiểu",
                        style = MikaType.BodyStrong,
                        color = Color.White,
                    )
                }
            }
        }
    }
}
