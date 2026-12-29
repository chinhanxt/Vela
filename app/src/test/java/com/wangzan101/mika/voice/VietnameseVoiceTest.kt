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

    /** The package for other people's phones: no laptop at home, the phone's own voice reads. */
    @Test fun withoutAHomeServerThePhoneReadsByItself() {
        val env = createEnv(); val settings = VoiceSettings(MemoryPrefs())
        seedVietnameseVoice(env, voiceSettings = settings, host = "", key = "")
        assertEquals(TtsSelectionController.SYSTEM_TTS_REF, env.tts.current())
        assertTrue(settings.state.value.enabled && settings.state.value.autoRead)
        // turned off by hand, it stays off
        settings.setAutoRead(false)
        seedVietnameseVoice(env, voiceSettings = settings, host = "", key = "")
        assertFalse(settings.state.value.autoRead)
    }

    @Test fun putOverAPackageWithAHomeServerNothingWaitsForItAnyMore() {
        val env = createEnv(installPackId = "dolphin-base-ctc-int8"); val settings = VoiceSettings(MemoryPrefs())
        seedVietnameseVoice(env, voiceSettings = settings, host = "http://10.0.0.1", key = "k")
        seedVietnameseVoice(env, voiceSettings = settings, host = "", key = "")
        val now = env.catalog.state.value
        assertTrue(now.services.none { it.id == VN_VOICE_SERVICE })
        assertEquals(TtsSelectionController.SYSTEM_TTS_REF, now.selections.tts)
        assertEquals(SttSelection.Model(OnDeviceCatalog.ref("dolphin-base-ctc-int8")), now.selections.stt)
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

    @Test fun zipformerLeadsOnceInstalledAndTheServerBacksItUp() {
        val env = createEnv(installPackId = "dolphin-base-ctc-int8")
        val settings = VoiceSettings(MemoryPrefs())
        seedVietnameseVoice(env, voiceSettings = settings, host = "http://10.0.0.1", key = "k")
        assertEquals(listOf(OnDeviceCatalog.ref("dolphin-base-ctc-int8")), env.catalog.state.value.selections.sttFallbacks)
        env.catalog.installVoicePack(testPackEntry("zipformer-vi-int8"))
        wireInstalledOnDeviceSttFallback(env)
        // as a backup at once; in the lead from the next start
        assertEquals(listOf(OnDeviceCatalog.ref("zipformer-vi-int8")), env.catalog.state.value.selections.sttFallbacks)
        seedVietnameseVoice(env, voiceSettings = settings, host = "http://10.0.0.1", key = "k")
        val zipformer = OnDeviceCatalog.ref("zipformer-vi-int8")
        // on the phone it heard 4 words in 100 wrong, short answers included, offline and in a fraction of a second
        assertEquals(SttSelection.Model(zipformer), env.catalog.state.value.selections.stt)
        assertEquals(VN_STT_REF, env.catalog.state.value.selections.sttFallbacks.first())
    }

    @Test fun choosingTheServerAgainIsKept() {
        val env = createEnv(installPackId = "zipformer-vi-int8")
        val settings = VoiceSettings(MemoryPrefs())
        seedVietnameseVoice(env, voiceSettings = settings, host = "http://10.0.0.1", key = "k")
        assertEquals(SttSelection.Model(OnDeviceCatalog.ref("zipformer-vi-int8")), env.catalog.state.value.selections.stt)
        env.stt.select(VN_STT_REF)
        wireInstalledOnDeviceSttFallback(env)
        seedVietnameseVoice(env, voiceSettings = settings, host = "http://10.0.0.1", key = "k")
        assertEquals(SttSelection.Model(VN_STT_REF), env.catalog.state.value.selections.stt)
    }

    @Test fun hostProberRacesEmulatorAndConfiguredHostAndHealsCatalogEndpoints() = runBlocking {
        val env = createEnv()
        seedVietnameseVoice(env, host = "http://192.168.1.20", key = "k")

        val winner = VnVoiceHostProber.probeAndHeal(
            environment = env,
            configuredHost = "http://192.168.1.20",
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

    @Test fun theTunnelIsRacedToo() {
        val list = VnVoiceHostProber.candidates("http://192.168.1.5", tunnel = "https://vela.example.org/")
        assertEquals("https://vela.example.org", list.last())
        assertTrue("http://192.168.1.5" in list)
    }

    @Test fun throughTheTunnelBothVoicesShareOneAddress() {
        val env = createEnv()
        seedVietnameseVoice(env, host = "http://10.0.0.1", key = "k")
        VnVoiceHostProber.healCatalogEndpoints(env, "https://vela.example.org")
        val models = env.catalog.state.value.models.filter { it.serviceId == VN_VOICE_SERVICE }
        assertEquals("https://vela.example.org/v1", models.first { it.id == VN_STT_MODEL_ID }.stt!!.endpoint)
        assertEquals("https://vela.example.org/v1", models.first { it.id == VN_TTS_MODEL_ID }.tts!!.endpoint)
        VnVoiceHostProber.healCatalogEndpoints(env, "http://10.0.0.1")
        assertEquals("http://10.0.0.1:8811/v1", env.catalog.state.value.models.first { it.serviceId == VN_VOICE_SERVICE && it.id == VN_STT_MODEL_ID }.stt!!.endpoint)
    }

    @Test fun aHostThatAnswersIsNotHeldBackByOneThatHangs() = runBlocking {
        val t0 = System.currentTimeMillis()
        val winner = VnVoiceHostProber.raceHosts(
            candidates = listOf("http://10.0.2.2", "http://127.0.0.1"),
            timeoutMs = 600L,
        ) { candidate ->
            // a blocking socket that cancellation cannot interrupt, like OkHttp's execute()
            if (candidate == "http://10.0.2.2") { Thread.sleep(1_200); false } else true
        }
        assertEquals("http://127.0.0.1", winner)
        assertTrue("took ${System.currentTimeMillis() - t0} ms", System.currentTimeMillis() - t0 < 500)
    }

    @Test fun hostProberMarksUnreachableWhenAllCandidatesTimeoutWithin600ms() = runBlocking {
        val winner = VnVoiceHostProber.raceHosts(
            candidates = listOf("http://10.0.2.2", "http://192.168.1.20"),
            timeoutMs = 120L,
        ) {
            delay(400)
            true
        }
        assertNull(winner)
        assertFalse(VnVoiceHostProber.hostReachable ?: true)
    }
}
