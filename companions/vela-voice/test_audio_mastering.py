"""Self-test & benchmark suite for audio_dsp_pipeline.py and wired voice-stack apps."""
from __future__ import annotations

import ast
import os
import py_compile
import sys
import time
from types import SimpleNamespace

import numpy as np
import pyloudnorm as pyln
import soxr

VOICE_STACK_DIR = os.path.dirname(os.path.abspath(__file__))
if VOICE_STACK_DIR not in sys.path:
    sys.path.insert(0, VOICE_STACK_DIR)

from audio_dsp_pipeline import (
    DEFAULT_DENOISER_ONNX_PATH,
    StreamingVoiceMaster48k,
    enhance_stt_audio_16k,
    filter_vi_whisper_segments,
    normalize_vi_tts_text,
)


def _true_peak_dbtp(x: np.ndarray, sr: int = 48_000) -> float:
    x4 = soxr.resample(np.asarray(x, dtype=np.float32), sr, sr * 4)
    return float(20.0 * np.log10(np.max(np.abs(x4)) + 1e-12))


def _make_synthetic_speech(
    sr: int,
    duration_s: float,
    amplitude: float = 0.14,
    seed: int = 42,
) -> tuple[np.ndarray, np.ndarray]:
    """Generate speech-like harmonic formants with active/pause envelope.

    Returns (signal, active_mask).
    """
    rng = np.random.default_rng(seed)
    t = np.arange(int(sr * duration_s), dtype=np.float32) / float(sr)
    # 30% silence/pause + 70% modulated harmonic speech formants
    env = np.zeros_like(t)
    # Syllabic bursts in [0.4s, duration_s - 0.3s]
    speech_region = (t >= 0.4) & (t <= duration_s - 0.3)
    syllable = 0.5 + 0.5 * np.sin(2.0 * np.pi * 3.5 * t)
    env[speech_region] = syllable[speech_region]
    active_mask = speech_region & (syllable > 0.35)

    f0 = 165.0 + 25.0 * np.sin(2.0 * np.pi * 1.2 * t)
    phase = 2.0 * np.pi * np.cumsum(f0) / float(sr)
    voice = (
        0.55 * np.sin(phase)
        + 0.30 * np.sin(2.0 * phase + 0.3)
        + 0.22 * np.sin(4.0 * phase + 0.7)
        + 0.15 * np.sin(2.0 * np.pi * 1450.0 * t)
        + 0.10 * np.sin(2.0 * np.pi * 2800.0 * t)
        + 0.03 * rng.standard_normal(t.size).astype(np.float32)
    )
    sig = (amplitude * env * voice).astype(np.float32)
    return sig, active_mask


def test_broadcast_master_48k() -> dict:
    sr = 48_000
    speech, _ = _make_synthetic_speech(sr, duration_s=3.2, amplitude=0.10, seed=7)
    chunk_size = 4800  # 100 ms chunks
    chunks = [speech[i : i + chunk_size] for i in range(0, len(speech), chunk_size)]

    master = StreamingVoiceMaster48k(sample_rate=sr)
    # Warm up once on a separate instance to isolate steady-state per-chunk timing
    _ = StreamingVoiceMaster48k(sample_rate=sr).process_chunk(chunks[0])

    out_chunks = []
    latencies_ms = []
    for idx, ch in enumerate(chunks):
        is_last = idx == len(chunks) - 1
        t0 = time.perf_counter()
        out_ch = master.process_chunk(ch, is_last=is_last)
        latencies_ms.append((time.perf_counter() - t0) * 1000.0)
        out_chunks.append(out_ch)

    mastered = np.concatenate(out_chunks)
    assert mastered.shape == speech.shape, f"Shape mismatch: {mastered.shape} vs {speech.shape}"
    assert abs(float(mastered[0])) < 1e-6, f"First sample not faded in: {mastered[0]}"
    assert abs(float(mastered[-1])) < 1e-6, f"Last sample not faded out: {mastered[-1]}"

    mean_ms = float(np.mean(latencies_ms))
    p95_ms = float(np.percentile(latencies_ms, 95))
    assert mean_ms < 3.0, f"Mean per-chunk latency {mean_ms:.3f} ms >= 3.0 ms"
    assert p95_ms < 3.0, f"P95 per-chunk latency {p95_ms:.3f} ms >= 3.0 ms"

    meter = pyln.Meter(sr)
    lufs_in = float(meter.integrated_loudness(speech))
    lufs_out = float(meter.integrated_loudness(mastered))
    lufs_gain = lufs_out - lufs_in
    assert lufs_gain > 2.0, f"Expected LUFS boost, got {lufs_in:.2f} -> {lufs_out:.2f}"

    tp_normal = _true_peak_dbtp(mastered, sr)
    assert tp_normal <= -0.9, f"True peak exceeded -0.9 dBTP: {tp_normal:.2f}"

    # Stress-test hot input against Limiter (-1.0 dBFS)
    hot_master = StreamingVoiceMaster48k(sample_rate=sr)
    hot_in = (speech * 8.0).astype(np.float32)
    hot_out = np.concatenate(
        [
            hot_master.process_chunk(hot_in[i : i + chunk_size], is_last=(i + chunk_size >= len(hot_in)))
            for i in range(0, len(hot_in), chunk_size)
        ]
    )
    tp_hot = _true_peak_dbtp(hot_out, sr)
    assert tp_hot <= -0.9, f"Hot True Peak exceeded -0.9 dBTP: {tp_hot:.2f}"

    # Sub-144-sample fade-in continuity, 2D shape safety, and zero-delay flush_tail()
    small_master = StreamingVoiceMaster48k(sample_rate=sr)
    tone = 0.25 * np.sin(2.0 * np.pi * 220.0 * np.arange(960, dtype=np.float32) / float(sr))
    s_chunks = [
        small_master.process_chunk(tone[0:48].reshape(1, 48)),
        small_master.process_chunk(tone[48:96].reshape(48, 1)),
        small_master.process_chunk(tone[96:192]),
        small_master.process_chunk(tone[192:]),
    ]
    streamed = np.concatenate(s_chunks)
    assert streamed.ndim == 1 and streamed.size == tone.size
    assert abs(float(streamed[0])) < 1e-6, f"Small-chunk fade-in start not zero: {streamed[0]}"
    assert small_master._fade_in_pos == StreamingVoiceMaster48k.FADE_SAMPLES
    tail_decay = small_master.flush_tail()
    assert tail_decay.size == StreamingVoiceMaster48k.FADE_SAMPLES, (
        f"Expected {StreamingVoiceMaster48k.FADE_SAMPLES} tail samples, got {tail_decay.size}"
    )
    assert abs(float(tail_decay[-1])) < 1e-6, f"Tail decay did not reach zero: {tail_decay[-1]}"
    assert small_master.flush_tail().size == 0, "Second flush_tail() should be empty"

    return {
        "mean_chunk_ms": mean_ms,
        "p95_chunk_ms": p95_ms,
        "lufs_in": lufs_in,
        "lufs_out": lufs_out,
        "lufs_gain_db": lufs_gain,
        "true_peak_normal_dbtp": tp_normal,
        "true_peak_hot_dbtp": tp_hot,
    }


def test_stt_denoise_and_conditioning() -> dict:
    # 1. Silent fast-exit checks
    t0 = time.perf_counter()
    out_empty, meta_empty = enhance_stt_audio_16k(np.zeros(400, dtype=np.float32))
    short_ms = (time.perf_counter() - t0) * 1000.0
    assert meta_empty["silent"] is True and len(out_empty) == 0

    t0 = time.perf_counter()
    out_sil, meta_sil = enhance_stt_audio_16k(np.full(16_000, 0.0005, dtype=np.float32))
    silent_ms = (time.perf_counter() - t0) * 1000.0
    assert meta_sil["silent"] is True and len(out_sil) == 0
    assert silent_ms < 1.0, f"Silent fast-exit took {silent_ms:.3f} ms (>= 1.0 ms)"

    # 2. Noisy speech: synthetic speech + 80Hz motor rumble + pink/white broadband noise + DC offset
    sr = 16_000
    clean_speech, active_mask = _make_synthetic_speech(sr, duration_s=3.0, amplitude=0.14, seed=11)
    pause_mask = ~active_mask
    t = np.arange(len(clean_speech), dtype=np.float32) / float(sr)
    rng = np.random.default_rng(123)

    motor_rumble = 0.045 * np.sin(2.0 * np.pi * 80.0 * t) + 0.025 * np.sin(2.0 * np.pi * 50.0 * t)
    white = rng.standard_normal(len(t)).astype(np.float32)
    # Simple pink-ish 1/f filter via cumulative moving average blend
    pink = np.convolve(white, np.ones(8, dtype=np.float32) / 8.0, mode="same")
    broadband_noise = 0.015 * white + 0.028 * pink
    noisy = (clean_speech + motor_rumble + broadband_noise + 0.03).astype(np.float32)

    snr_in_db = float(
        20.0
        * np.log10(
            (np.sqrt(np.mean(noisy[active_mask] ** 2)) + 1e-8)
            / (np.sqrt(np.mean(noisy[pause_mask] ** 2)) + 1e-8)
        )
    )

    t0 = time.perf_counter()
    enhanced, meta = enhance_stt_audio_16k(noisy)
    stt_ms = (time.perf_counter() - t0) * 1000.0
    assert meta["silent"] is False and meta["denoised"] is True
    assert len(enhanced) == len(noisy)

    snr_out_db = float(
        20.0
        * np.log10(
            (np.sqrt(np.mean(enhanced[active_mask] ** 2)) + 1e-8)
            / (np.sqrt(np.mean(enhanced[pause_mask] ** 2)) + 1e-8)
        )
    )
    snr_gain_db = snr_out_db - snr_in_db
    assert snr_gain_db > 4.0, f"Expected substantial SNR improvement, got +{snr_gain_db:.2f} dB"

    # 3. Quiet speaker auto-gain boost
    quiet_speech, q_mask = _make_synthetic_speech(sr, duration_s=2.0, amplitude=0.03, seed=21)
    q_in_rms = float(np.sqrt(np.mean(quiet_speech[q_mask] ** 2)))
    q_out, q_meta = enhance_stt_audio_16k(quiet_speech)
    q_out_rms = float(np.sqrt(np.mean(q_out[q_mask] ** 2)))
    assert q_meta["gain"] > 1.5, f"Quiet speaker was not boosted: gain={q_meta['gain']}"
    assert q_out_rms > q_in_rms * 1.5
    assert np.max(np.abs(q_out)) <= 1.0

    # 3b. Short 0.8s noisy command skips noisereduce (< 24_000 samples) to protect fricatives
    short_cmd, _ = _make_synthetic_speech(sr, duration_s=0.8, amplitude=0.14, seed=31)
    short_noisy = (short_cmd + 0.025 * rng.standard_normal(len(short_cmd)).astype(np.float32)).astype(np.float32)
    short_out, short_meta = enhance_stt_audio_16k(short_noisy)
    assert short_meta["silent"] is False and short_meta["denoised"] is False, (
        f"Expected short 0.8s command to skip noisereduce, got meta={short_meta}"
    )
    assert len(short_out) == len(short_noisy)

    # 4. Optional deep ONNX denoiser hook
    onnx_gain_db = None
    if os.path.exists(DEFAULT_DENOISER_ONNX_PATH):
        enhanced_onnx, meta_onnx = enhance_stt_audio_16k(noisy, deep_onnx=True)
        assert meta_onnx["deep_onnx"] is True and len(enhanced_onnx) == len(noisy)
        snr_onnx_db = float(
            20.0
            * np.log10(
                (np.sqrt(np.mean(enhanced_onnx[active_mask] ** 2)) + 1e-8)
                / (np.sqrt(np.mean(enhanced_onnx[pause_mask] ** 2)) + 1e-8)
            )
        )
        onnx_gain_db = snr_onnx_db - snr_in_db

    return {
        "short_fast_exit_ms": short_ms,
        "silent_fast_exit_ms": silent_ms,
        "stt_cond_ms": stt_ms,
        "snr_in_db": snr_in_db,
        "snr_out_db": snr_out_db,
        "snr_gain_db": snr_gain_db,
        "onnx_snr_gain_db": onnx_gain_db,
        "quiet_gain": q_meta["gain"],
    }


def test_vi_hallucination_filter() -> int:
    hallucinations = [
        "Cảm ơn các bạn đã xem video!",
        "cảm ơn các bạn đã theo dõi",
        "Cảm ơn quý vị đã theo dõi.",
        "Hãy đăng ký kênh",
        "Đăng ký kênh!",
        "Nhấn chuông thông báo",
        "Hẹn gặp lại các bạn",
        "Like và share",
        "Subtitles by Amara.org",
        "Amara.org",
        "Ghiền Mì Gõ",
        "La La School",
    ]
    segs = [SimpleNamespace(text=h, no_speech_prob=0.1, avg_logprob=-0.2, compression_ratio=1.1) for h in hallucinations]
    filtered = filter_vi_whisper_segments(segs)
    assert filtered == "", f"Hallucinations leaked: {filtered!r}"

    # Coupled metric gates: short-command retention + garbage/hallucination rejection
    mixed = [
        SimpleNamespace(text="Mở Zalo", no_speech_prob=0.62, avg_logprob=-0.35, compression_ratio=1.1),
        SimpleNamespace(text="Tắt đèn", no_speech_prob=0.08, avg_logprob=-0.92, compression_ratio=1.1),
        SimpleNamespace(text="Nhiễu ghép", no_speech_prob=0.70, avg_logprob=-0.65, compression_ratio=1.1),
        SimpleNamespace(text="Im lặng hoàn toàn", no_speech_prob=0.92, avg_logprob=-0.20, compression_ratio=1.1),
        SimpleNamespace(text="Bật đèn pin", no_speech_prob=0.10, avg_logprob=-1.30, compression_ratio=1.1),
        SimpleNamespace(text="Đặt báo thức", no_speech_prob=0.10, avg_logprob=-0.20, compression_ratio=2.3),
        SimpleNamespace(text="Kiểm tra thời tiết hôm nay.", no_speech_prob=0.05, avg_logprob=-0.25, compression_ratio=1.2),
        SimpleNamespace(text="Cảm ơn các bạn đã xem video", no_speech_prob=0.05, avg_logprob=-0.20, compression_ratio=1.1),
    ]
    out = filter_vi_whisper_segments(mixed)
    assert out == "Mở Zalo Tắt đèn Kiểm tra thời tiết hôm nay.", (
        f"Unexpected mixed filter output: {out!r}"
    )
    return len(hallucinations)


def test_vi_tts_text_normalizer() -> None:
    raw = (
        "## **Thông báo** `v1`\n"
        "Xem [bảng giá](https://example.com/price) hoặc https://foo.bar/baz và www.test.vn.\n"
        "```python\nprint('ignore me')\n```\n"
        "Giá từ 10-20k, ly nhỏ 1.5k, ly lớn 2,5K, gói 1.5tr hoặc 2,5 triệu.\n"
        "Liên hệ BS. CK2 hoặc BS CK1 theo số 091.234.5678."
    )
    norm = normalize_vi_tts_text(raw)
    for forbidden in ("```", "https://", "www.", "**", "##", "`", "print"):
        assert forbidden not in norm, f"Forbidden token {forbidden!r} remained in {norm!r}"
    for expected in (
        "bảng giá",
        "10 đến 20 nghìn",
        "1 phẩy 5 nghìn",
        "2 phẩy 5 nghìn",
        "1 phẩy 5 triệu",
        "2 phẩy 5 triệu",
        "Bác sĩ chuyên khoa hai",
        "Bác sĩ chuyên khoa một",
        "091 234 5678",
    ):
        assert expected in norm, f"Expected {expected!r} in {norm!r}"


def test_server_files_syntax_and_wiring() -> None:
    for fname in ("audio_dsp_pipeline.py", "asr_server.py"):
        fpath = os.path.join(VOICE_STACK_DIR, fname)
        py_compile.compile(fpath, doraise=True)
        with open(fpath, "r", encoding="utf-8") as f:
            ast.parse(f.read(), filename=fpath)

    vieneu_app = os.path.join(VOICE_STACK_DIR, "VieNeu-TTS/apps/openai_speech.py")
    if os.path.isfile(vieneu_app):
        py_compile.compile(vieneu_app, doraise=True)
        with open(vieneu_app, "r", encoding="utf-8") as f:
            ast.parse(f.read(), filename=vieneu_app)

    with open(os.path.join(VOICE_STACK_DIR, "asr_server.py"), "r", encoding="utf-8") as f:
        asr_src = f.read()
    for token in (
        "enhance_stt_audio_16k",
        "filter_vi_whisper_segments",
        '"threshold": 0.52',
        '"neg_threshold": 0.36',
        '"min_speech_duration_ms": 180',
        '"speech_pad_ms": 180',
        "no_speech_threshold=0.50",
        "compression_ratio_threshold=2.2",
        "repetition_penalty=1.12",
        "no_repeat_ngram_size=3",
        '@app.api_route("/v1"',
        '"dsp": "pedalboard+noisereduce+silero_v6"',
    ):
        assert token in asr_src, f"Missing {token!r} in asr_server.py"

    if os.path.isfile(vieneu_app):
        with open(vieneu_app, "r", encoding="utf-8") as f:
            tts_src = f.read()
        for token in (
            "StreamingVoiceMaster48k",
            "normalize_vi_tts_text",
            "master.process_chunk",
            "master.flush_tail()",
            "c1d = np.asarray(chunk, dtype=np.float32).reshape(-1)",
            '@app.api_route("/v1"',
            '"mastering": "pedalboard_broadcast_48k_lufs16"',
        ):
            assert token in tts_src, f"Missing {token!r} in openai_speech.py"


def main() -> None:
    test_server_files_syntax_and_wiring()
    test_vi_tts_text_normalizer()
    rejected_count = test_vi_hallucination_filter()
    master_metrics = test_broadcast_master_48k()
    stt_metrics = test_stt_denoise_and_conditioning()

    print(f"Python: {sys.executable}")
    print(
        f"[48k Master] chunk_mean={master_metrics['mean_chunk_ms']:.3f}ms "
        f"chunk_p95={master_metrics['p95_chunk_ms']:.3f}ms "
        f"LUFS: {master_metrics['lufs_in']:.2f} -> {master_metrics['lufs_out']:.2f} "
        f"(+{master_metrics['lufs_gain_db']:.2f} LU) "
        f"TruePeak(norm)={master_metrics['true_peak_normal_dbtp']:.2f}dBTP "
        f"TruePeak(hot)={master_metrics['true_peak_hot_dbtp']:.2f}dBTP"
    )
    print(
        f"[16k STT] silent_exit={stt_metrics['silent_fast_exit_ms']:.3f}ms "
        f"short_exit={stt_metrics['short_fast_exit_ms']:.3f}ms "
        f"cond_time={stt_metrics['stt_cond_ms']:.2f}ms "
        f"SNR: {stt_metrics['snr_in_db']:.2f} -> {stt_metrics['snr_out_db']:.2f} dB "
        f"(+{stt_metrics['snr_gain_db']:.2f} dB) "
        f"deep_onnx_gain=+{stt_metrics['onnx_snr_gain_db']:.2f} dB "
        f"quiet_gain={stt_metrics['quiet_gain']:.2f}x"
    )
    print(f"[VI Filter] 100% rejected ({rejected_count}/{rejected_count} YouTube hallucinations + metric gates)")
    print("ALL TESTS PASSED")


if __name__ == "__main__":
    main()
