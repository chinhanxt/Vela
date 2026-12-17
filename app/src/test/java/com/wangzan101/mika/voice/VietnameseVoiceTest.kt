package com.wangzan101.mika.voice

import com.wangzan101.mika.settings.FeatureFlagsCapsuleTest.MemoryPrefs
import com.wangzan101.mika.settings.VoiceSettings
import com.wangzan101.mika.voice.model.FakeVoiceProviderAccountSource
import com.wangzan101.mika.voice.model.MemoryVoiceCatalogBackend
import com.wangzan101.mika.voice.model.SttSelection
import com.wangzan101.mika.voice.model.TtsSelectionController
import com.wangzan101.mika.voice.model.VoiceAccountResolver
import com.wangzan101.mika.voice.model.VoiceAdapterRegistry
import com.wangzan101.mika.voice.model.VoiceCatalogStore
import com.wangzan101.mika.voice.model.VoiceModelEnvironment
import com.wangzan101.mika.voice.model.adapters.testPackEntry
import com.wangzan101.mika.voice.model.testCredentialStore
import com.wangzan101.mika.voice.ondevice.OnDeviceCatalog
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VietnameseVoiceTest {
    private fun createEnv(installPackId: String? = null): VoiceModelEnvironment {
        val store = testCredentialStore()
        val catalog = VoiceCatalogStore(MemoryVoiceCatalogBackend(), migrated = true)
        if (installPackId != null) {
            catalog.installVoicePack(testPackEntry(installPackId))
        }
        return VoiceModelEnvironment(
            catalog = catalog,
            accountResolver = VoiceAccountResolver(FakeVoiceProviderAccountSource(), store),
            registry = VoiceAdapterRegistry(),
            credentials = store,
            credentialStore = store,
        )
    }

    @Test fun seedsPhoWhisperAndVieNeuWith25VoicesFallbacksAndVoiceSettings() {
        val env = createEnv(installPackId = "dolphin-base-ctc-int8")
        val settings = VoiceSettings(MemoryPrefs())

        seedVietnameseVoice(env, voiceSettings = settings, host = "", key = "k")
        assertTrue(env.catalog.state.value.services.none { it.id == VN_VOICE_SERVICE })

        seedVietnameseVoice(env, voiceSettings = settings, host = "http://10.0.0.1", key = "k")
        val selections = env.catalog.state.value.selections
        val stt = selections.stt as SttSelection.Model
        val sttModel = env.stt.requireModel(stt.ref).model
        val ttsModel = env.tts.requireModel(env.tts.current()!!).model

        assertEquals("http://10.0.0.1:8811/v1", sttModel.stt?.endpoint)
        assertEquals("vi", sttModel.stt?.language)
        assertEquals("http://10.0.0.1:8812/v1", ttsModel.tts?.endpoint)
        assertEquals(25, VIENEU_VOICES.size)
        assertEquals(VIENEU_VOICES, ttsModel.tts?.voices)
        assertEquals("Trúc Ly", ttsModel.tts?.voice)
        assertTrue("Mai Anh" in ttsModel.tts!!.voices)

        // System TTS fallback [0] + On-device STT fallback [0]
        assertEquals(listOf(TtsSelectionController.SYSTEM_TTS_REF), selections.ttsFallbacks)
        assertEquals(listOf(OnDeviceCatalog.ref("dolphin-base-ctc-int8")), selections.sttFallbacks)

        // VoiceSettings defaults configured on seed
        assertTrue(settings.state.value.enabled)
        assertTrue(settings.state.value.streaming)
        assertTrue(settings.state.value.autoRead)
        assertTrue(settings.state.value.speakTool)
        assertEquals("Trúc Ly", settings.state.value.voice)

        // Keeps the user's subsequent choice
        env.tts.select(null)
        seedVietnameseVoice(env, voiceSettings = settings, host = "http://10.0.0.1", key = "k")
        assertNull(env.tts.current())
    }

    @Test fun hostProberRacesEmulatorAndConfiguredHostAndHealsCatalogEndpoints() = runBlocking {
        val env = createEnv()
        seedVietnameseVoice(env, host = "http://192.168.92.169", key = "k")

        val winner = VnVoiceHostProber.probeAndHeal(
            environment = env,
            configuredHost = "http://192.168.92.169",
            timeoutMs = 600L,
        ) { candidate ->
            when (candidate) {
                "http://10.0.2.2" -> {
                    delay(15)
                    true
                }
                else -> {
                    delay(500)
                    false
                }
            }
        }

        assertEquals("http://10.0.2.2", winner)
        assertEquals(true, VnVoiceHostProber.hostReachable)
        val stt = env.catalog.state.value.selections.stt as SttSelection.Model
        assertEquals("http://10.0.2.2:8811/v1", env.stt.requireModel(stt.ref).model.stt?.endpoint)
        assertEquals("http://10.0.2.2:8812/v1", env.tts.requireModel(env.tts.current()!!).model.tts?.endpoint)
    }

    @Test fun hostProberMarksUnreachableWhenAllCandidatesTimeoutWithin600ms() = runBlocking {
        val winner = VnVoiceHostProber.raceHosts(
            candidates = listOf("http://10.0.2.2", "http://192.168.92.169"),
            timeoutMs = 120L,
        ) {
            delay(400)
            true
        }
        assertNull(winner)
        assertFalse(VnVoiceHostProber.hostReachable ?: true)
    }
}
