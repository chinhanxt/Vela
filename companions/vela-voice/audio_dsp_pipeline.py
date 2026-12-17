"""Shared DSP pipeline for PhoWhisper 16kHz ASR conditioning and VieNeu-TTS 48kHz broadcast mastering."""
from __future__ import annotations

import logging
import math
import os
import re
import threading
import unicodedata
from typing import Any, Iterable, Optional

import noisereduce as nr
import numpy as np
import pedalboard as pb
import soxr

log = logging.getLogger("voice_stack.dsp")

STT_SAMPLE_RATE = 16_000
TTS_SAMPLE_RATE = 48_000
DEFAULT_DENOISER_ONNX_PATH = os.environ.get(
    "VELA_DENOISER_ONNX",
    os.path.expanduser(
        "~/.cache/huggingface/hub/models--pnnbao-ump--VieNeu-TTS-v3-Turbo/"
        "snapshots/b5daee790bf7f94da74232259b4d8388dd2b80a7/denoiser.onnx"
    ),
)

# ── Thread-local 16kHz STT Pedalboard & Limiter ──────────────────────────────

_STT_TLS = threading.local()


def _get_stt_chains() -> tuple[pb.Pedalboard, pb.Pedalboard, pb.Limiter]:
    pre_board = getattr(_STT_TLS, "pre_board", None)
    board = getattr(_STT_TLS, "board", None)
    limiter = getattr(_STT_TLS, "limiter", None)
    if pre_board is None or board is None or limiter is None:
        pre_board = pb.Pedalboard(
            [
                pb.HighpassFilter(cutoff_frequency_hz=85.0),
                pb.LowpassFilter(cutoff_frequency_hz=7600.0),
            ]
        )
        board = pb.Pedalboard(
            [
                pb.NoiseGate(threshold_db=-46.0, ratio=1.6, attack_ms=2.0, release_ms=130.0),
                pb.Compressor(threshold_db=-12.0, ratio=2.5, attack_ms=4.0, release_ms=80.0),
            ]
        )
        limiter = pb.Limiter(threshold_db=-1.0, release_ms=40.0)
        _STT_TLS.pre_board = pre_board
        _STT_TLS.board = board
        _STT_TLS.limiter = limiter
    return pre_board, board, limiter


# ── Optional ONNX Deep Denoiser (resemble-enhance ONNX UNet @ 44.1 kHz) ──────

_ONNX_N_FFT = 1680
_ONNX_HOP = 420
_ONNX_RATE = 44_100
_ONNX_WIN = 0.5 - 0.5 * np.cos(2.0 * np.pi * np.arange(_ONNX_N_FFT) / _ONNX_N_FFT)
_ONNX_LOCK = threading.Lock()
_ONNX_DENOISER: Optional["OnnxDenoiser"] = None


class OnnxDenoiser:
    """Torch-free resemble-enhance ONNX UNet denoiser."""

    def __init__(self, onnx_path: str, providers=None, sess_options=None):
        import onnxruntime as ort

        if sess_options is None:
            sess_options = ort.SessionOptions()
            sess_options.intra_op_num_threads = 2
            sess_options.inter_op_num_threads = 1
        self.sess = ort.InferenceSession(
            onnx_path, sess_options, providers=providers or ["CPUExecutionProvider"]
        )

    @staticmethod
    def _stft(x: np.ndarray) -> np.ndarray:
        pad = _ONNX_N_FFT // 2
        xp = np.pad(x, (pad, pad), mode="reflect")
        n = 1 + (len(xp) - _ONNX_N_FFT) // _ONNX_HOP
        idx = np.arange(_ONNX_N_FFT)[None, :] + _ONNX_HOP * np.arange(n)[:, None]
        frames = xp[idx] * _ONNX_WIN[None, :]
        spec = np.fft.rfft(frames, n=_ONNX_N_FFT, axis=1).T
        return spec[:, :-1]

    @staticmethod
    def _istft(spec: np.ndarray, out_len: int) -> np.ndarray:
        spec = np.concatenate([spec, spec[:, -1:]], axis=1)
        frames = np.fft.irfft(spec, n=_ONNX_N_FFT, axis=0) * _ONNX_WIN[:, None]
        t_steps = spec.shape[1]
        siglen = _ONNX_N_FFT + _ONNX_HOP * (t_steps - 1)
        out = np.zeros(siglen, dtype=np.float64)
        wsum = np.zeros(siglen, dtype=np.float64)
        w2 = _ONNX_WIN ** 2
        for i in range(t_steps):
            s = i * _ONNX_HOP
            out[s : s + _ONNX_N_FFT] += frames[:, i]
            wsum[s : s + _ONNX_N_FFT] += w2
        out = out / np.maximum(wsum, 1e-11)
        pad = _ONNX_N_FFT // 2
        out = out[pad : siglen - pad]
        if len(out) < out_len:
            out = np.pad(out, (0, out_len - len(out)))
        return out[:out_len].astype(np.float32)

    def denoise(self, wav: np.ndarray, sr: int) -> np.ndarray:
        wav = np.asarray(wav, dtype=np.float32).reshape(-1)
        if len(wav) == 0:
            return wav
        if sr != _ONNX_RATE:
            wav = soxr.resample(wav, sr, _ONNX_RATE).astype(np.float32)
        orig_len = len(wav)
        abs_max = max(float(np.max(np.abs(wav))), 1e-7)
        w = np.pad(wav / abs_max, (0, 441))
        w = w / (np.max(np.abs(w)) + 1e-7)
        spec = self._stft(w)
        mag = np.abs(spec)
        phi = np.angle(spec)
        sep_mag, sep_cos, sep_sin = self.sess.run(
            None,
            {
                "mag": mag[None].astype(np.float32),
                "cos": np.cos(phi)[None].astype(np.float32),
                "sin": np.sin(phi)[None].astype(np.float32),
            },
        )
        out_spec = sep_mag[0] * (sep_cos[0] + 1j * sep_sin[0])
        cleaned = self._istft(out_spec, out_len=len(w))
        return (cleaned[:orig_len] * abs_max).astype(np.float32)


def _get_onnx_denoiser(onnx_path: str = DEFAULT_DENOISER_ONNX_PATH) -> Optional[OnnxDenoiser]:
    global _ONNX_DENOISER
    if _ONNX_DENOISER is not None:
        return _ONNX_DENOISER
    with _ONNX_LOCK:
        if _ONNX_DENOISER is None and os.path.exists(onnx_path):
            _ONNX_DENOISER = OnnxDenoiser(onnx_path)
    return _ONNX_DENOISER


# ── 1. STT 16kHz Speech Denoising & Conditioning ─────────────────────────────

def enhance_stt_audio_16k(
    audio: np.ndarray,
    *,
    deep_onnx: bool = False,
    denoiser_onnx_path: str = DEFAULT_DENOISER_ONNX_PATH,
) -> tuple[np.ndarray, dict[str, Any]]:
    """Condition 16kHz mono float32 speech before Whisper inference.

    Returns (conditioned_audio, meta). Silent/sub-50ms clips fast-exit with
    meta['silent'] = True.
    """
    x = np.asarray(audio, dtype=np.float32).reshape(-1)
    if x.size < 800:
        return np.zeros(0, dtype=np.float32), {"silent": True, "snr_db": 0.0}

    # Remove DC offset
    x = (x - float(np.mean(x))).astype(np.float32)

    # Pre-VAD energy check
    rms = float(np.sqrt(np.mean(x * x)))
    peak = float(np.max(np.abs(x)))
    if rms < 0.0022 and peak < 0.012:
        return np.zeros(0, dtype=np.float32), {"silent": True, "snr_db": 0.0}

    # 20ms (320-sample) frame RMS percentile SNR estimate
    n_frames = x.size // 320
    frames = x[: n_frames * 320].reshape(n_frames, 320)
    frame_rms = np.sqrt(np.mean(frames * frames, axis=1))
    noise_p15 = float(np.percentile(frame_rms, 15))
    speech_p90 = float(np.percentile(frame_rms, 90))
    snr_db = float(20.0 * math.log10((speech_p90 + 1e-7) / (noise_p15 + 1e-7)))

    # Adaptive spectral gating only when noisy AND >= 1.5s so short 0.6-1.2s commands keep fricatives intact
    denoised = False
    if snr_db < 15.0 and x.size >= 24_000:
        x = nr.reduce_noise(
            y=x,
            sr=STT_SAMPLE_RATE,
            stationary=True,
            prop_decrease=0.68,
            n_fft=512,
            hop_length=128,
        ).astype(np.float32)
        denoised = True

    # Optional deep ONNX UNet denoiser hook
    used_onnx = False
    if deep_onnx:
        den = _get_onnx_denoiser(denoiser_onnx_path)
        if den is not None:
            cleaned_44k = den.denoise(x, STT_SAMPLE_RATE)
            x = soxr.resample(cleaned_44k, _ONNX_RATE, STT_SAMPLE_RATE).astype(np.float32)
            used_onnx = True

    # Bandpass before auto-gain so sub-85Hz rumble does not skew RMS normalization
    pre_board, board, limiter = _get_stt_chains()
    x = np.asarray(pre_board(x, STT_SAMPLE_RATE, reset=True), dtype=np.float32)

    # Quiet-speaker auto-gain normalizer toward -18.5 dBFS (0.119) BEFORE NoiseGate
    n_post = x.size // 320
    if n_post > 0:
        post_frames = x[: n_post * 320].reshape(n_post, 320)
        post_rms = np.sqrt(np.mean(post_frames * post_frames, axis=1))
        active = post_rms[post_rms > 0.01]  # above -40 dBFS
        if active.size == 0:
            thresh = float(np.percentile(post_rms, 75))
            active = post_rms[post_rms >= thresh]
        active_rms = float(np.sqrt(np.mean(active * active))) if active.size else float(np.sqrt(np.mean(x * x)))
    else:
        active_rms = float(np.sqrt(np.mean(x * x)))

    gain = float(np.clip(0.119 / max(active_rms, 1e-6), 0.5, 6.0))
    x = (x * gain).astype(np.float32)

    # Pedalboard NoiseGate (-46 dB) + Compressor + Limiter at normalized speech level
    x = np.asarray(board(x, STT_SAMPLE_RATE, reset=True), dtype=np.float32)
    x = np.asarray(limiter(x, STT_SAMPLE_RATE, reset=True), dtype=np.float32)

    return x, {
        "silent": False,
        "snr_db": snr_db,
        "denoised": denoised,
        "deep_onnx": used_onnx,
        "gain": gain,
        "rms": rms,
        "peak": peak,
    }


# ── 2. Vietnamese Whisper Hallucination Filter ───────────────────────────────

def _normalize_vi_match(text: str) -> str:
    text = text.replace("đ", "d").replace("Đ", "D")
    nfd = unicodedata.normalize("NFD", text)
    stripped = "".join(ch for ch in nfd if unicodedata.category(ch) != "Mn")
    lowered = stripped.lower()
    cleaned = re.sub(r"[^a-z0-9]+", " ", lowered)
    return " ".join(cleaned.split())


_RAW_VI_HALLUCINATIONS = (
    "cam on cac ban da xem video",
    "cam on cac ban da theo doi",
    "cam on quy vi da theo doi",
    "hay dang ky kenh",
    "dang ky kenh",
    "nhan chuong thong bao",
    "hen gap lai cac ban",
    "like va share",
    "subtitles by",
    "amara.org",
    "ghiền mì gõ",
    "la la school",
)
_VI_HALLUCINATION_NORMS = frozenset(_normalize_vi_match(p) for p in _RAW_VI_HALLUCINATIONS)


def _is_vi_hallucination(text: str) -> bool:
    norm = _normalize_vi_match(text)
    if not norm:
        return True
    if norm in _VI_HALLUCINATION_NORMS:
        return True
    if norm.startswith("subtitles by") or "amara org" in norm:
        return True
    return False


def filter_vi_whisper_segments(segments: Iterable[Any]) -> str:
    """Filter low-confidence/repetitive Whisper segments and YouTube hallucinations."""
    kept: list[str] = []
    for seg in segments:
        no_speech_prob = getattr(seg, "no_speech_prob", 0.0)
        avg_logprob = getattr(seg, "avg_logprob", 0.0)
        compression_ratio = getattr(seg, "compression_ratio", 1.0)
        if no_speech_prob is None:
            no_speech_prob = 0.0
        if avg_logprob is None:
            avg_logprob = 0.0
        if compression_ratio is None:
            compression_ratio = 1.0
        if (no_speech_prob > 0.65 and avg_logprob < -0.60) or no_speech_prob > 0.90 or avg_logprob < -1.25 or compression_ratio > 2.2:
            continue
        text = (getattr(seg, "text", "") or "").strip()
        if not text or _is_vi_hallucination(text):
            continue
        kept.append(text)
    return " ".join(kept).strip()


# ── 3. Vietnamese TTS Text Pre-Normalizer ────────────────────────────────────

_RE_FENCED_CODE = re.compile(r"```[\s\S]*?```")
_RE_MD_LINK = re.compile(r"\[([^\]]+)\]\((?:https?://|www\.)[^)\s]+\)")
_RE_BARE_URL = re.compile(r"(?:https?://|www\.)\S+", re.IGNORECASE)
_RE_MD_HEADING = re.compile(r"(?m)^\s*#{1,6}\s*")
_RE_MD_MARKERS = re.compile(r"\*\*|__|`|#")

_RE_RANGE_K = re.compile(r"(\d+(?:[.,]\d+)?)\s*-\s*(\d+(?:[.,]\d+)?)\s*[kK]\b")
_RE_SINGLE_K = re.compile(r"(\d+(?:[.,]\d+)?)\s*[kK]\b")
_RE_TR_DECIMAL = re.compile(r"(\d+)[.,](\d+)\s*(?:tr|triệu)\b", re.IGNORECASE)
_RE_TR_INT = re.compile(r"(\d+)\s*tr\b", re.IGNORECASE)
_RE_PHONE_DOT = re.compile(r"\b0\d{1,3}\.\d{3,4}\.\d{3,4}\b")
_RE_BSCK2 = re.compile(r"\bBS\.?\s*CK\s*2\b", re.IGNORECASE)
_RE_BSCK1 = re.compile(r"\bBS\.?\s*CK\s*1\b", re.IGNORECASE)


def _fmt_decimal_phay(num_str: str) -> str:
    return re.sub(r"[.,]", " phẩy ", num_str)


def normalize_vi_tts_text(text: str) -> str:
    """Pre-normalize markdown, URLs, and Vietnamese shorthands for VieNeu-TTS."""
    if not text:
        return ""
    s = _RE_FENCED_CODE.sub(" ", text)
    s = _RE_MD_LINK.sub(r"\1", s)
    s = _RE_BARE_URL.sub(" ", s)
    s = _RE_MD_HEADING.sub("", s)
    s = _RE_MD_MARKERS.sub("", s)

    s = _RE_RANGE_K.sub(
        lambda m: f"{_fmt_decimal_phay(m.group(1))} đến {_fmt_decimal_phay(m.group(2))} nghìn",
        s,
    )
    s = _RE_SINGLE_K.sub(lambda m: f"{_fmt_decimal_phay(m.group(1))} nghìn", s)
    s = _RE_TR_DECIMAL.sub(r"\1 phẩy \2 triệu", s)
    s = _RE_TR_INT.sub(r"\1 triệu", s)
    s = _RE_PHONE_DOT.sub(lambda m: m.group(0).replace(".", " "), s)
    s = _RE_BSCK2.sub("Bác sĩ chuyên khoa hai", s)
    s = _RE_BSCK1.sub("Bác sĩ chuyên khoa một", s)

    return " ".join(s.split()).strip()


# ── 4. Stateful 48kHz Streaming Broadcast Voice Master ───────────────────────

class StreamingVoiceMaster48k:
    """Per-request stateful 48kHz broadcast mastering chain for streaming TTS."""

    FADE_SAMPLES = 144  # 3 ms @ 48 kHz

    def __init__(self, sample_rate: int = TTS_SAMPLE_RATE):
        self.sample_rate = sample_rate
        self._fade_in_pos = 0
        self._last_sample = 0.0
        self.board = pb.Pedalboard(
            [
                pb.HighpassFilter(cutoff_frequency_hz=85.0),
                pb.LowShelfFilter(cutoff_frequency_hz=195.0, gain_db=1.4, q=0.75),
                pb.PeakFilter(cutoff_frequency_hz=340.0, gain_db=-1.6, q=1.2),
                pb.PeakFilter(cutoff_frequency_hz=3100.0, gain_db=2.5, q=0.95),
                pb.PeakFilter(cutoff_frequency_hz=6800.0, gain_db=-1.8, q=1.8),
                pb.Compressor(threshold_db=-19.0, ratio=2.8, attack_ms=5.0, release_ms=85.0),
                pb.Gain(gain_db=2.8),
                pb.Limiter(threshold_db=-1.0, release_ms=45.0),
                pb.Gain(gain_db=-1.4),  # enforce <= -0.9 dBTP ceiling after JUCE Limiter's 0 dBFS clip
            ]
        )

    def process_chunk(self, chunk: np.ndarray, is_last: bool = False) -> np.ndarray:
        arr = np.asarray(chunk, dtype=np.float32).reshape(-1)
        if arr.size == 0:
            return np.zeros(0, dtype=np.float32)

        out = np.asarray(self.board(arr, self.sample_rate, reset=False), dtype=np.float32).reshape(-1).copy()

        if self._fade_in_pos < self.FADE_SAMPLES and out.size > 0:
            rem = self.FADE_SAMPLES - self._fade_in_pos
            n_in = min(rem, out.size)
            idx = np.arange(self._fade_in_pos, self._fade_in_pos + n_in, dtype=np.float32)
            fade_in = 0.5 * (1.0 - np.cos(np.pi * idx / float(self.FADE_SAMPLES)))
            out[:n_in] *= fade_in
            self._fade_in_pos += n_in

        if is_last and out.size > 0:
            n_out = min(self.FADE_SAMPLES, out.size)
            fade_out = 0.5 * (
                1.0 + np.cos(np.pi * np.arange(1, n_out + 1, dtype=np.float32) / float(max(n_out, 1)))
            )
            out[-n_out:] *= fade_out

        if out.size > 0:
            self._last_sample = float(out[-1])

        return out

    def flush_tail(self) -> np.ndarray:
        """Return a 144-sample (3 ms) raised-cosine decay from _last_sample down to 0.0."""
        last = self._last_sample
        if abs(last) < 1e-5:
            return np.zeros(0, dtype=np.float32)
        self._last_sample = 0.0
        idx = np.arange(1, self.FADE_SAMPLES + 1, dtype=np.float32)
        decay = 0.5 * (1.0 + np.cos(np.pi * idx / float(self.FADE_SAMPLES)))
        return (last * decay).astype(np.float32)
