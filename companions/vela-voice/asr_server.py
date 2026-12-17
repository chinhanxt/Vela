import logging
import os
import struct
import sys
import tempfile
import threading
import time
from typing import Optional

import numpy as np
from fastapi import FastAPI, File, Form, Header, HTTPException, UploadFile
from fastapi.responses import PlainTextResponse
from faster_whisper import WhisperModel
from faster_whisper.audio import decode_audio

_THIS_DIR = os.path.dirname(os.path.abspath(__file__))
if _THIS_DIR not in sys.path:
    sys.path.insert(0, _THIS_DIR)

from audio_dsp_pipeline import enhance_stt_audio_16k, filter_vi_whisper_segments

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
log = logging.getLogger("phowhisper.api")

MODEL_DIR = os.environ.get("ASR_MODEL", os.path.expanduser("~/voice-stack/models/phowhisper-medium-ct2"))
DEVICE = os.environ.get("ASR_DEVICE", "cuda")
COMPUTE = os.environ.get("ASR_COMPUTE", "float16")
KEY = os.environ.get("VOICE_API_KEY", "")

SAMPLE_RATE = 16_000
SHORT_COMMAND_MAX_SECONDS = 8.0
VAD_PARAMETERS = {
    "threshold": 0.52,
    "neg_threshold": 0.36,
    "min_speech_duration_ms": 180,
    "min_silence_duration_ms": 280,
    "speech_pad_ms": 180,
}
DEFAULT_VI_PROMPT = (
    "Vela, trợ lý giọng nói tiếng Việt. Mở Zalo, MoMo, VNeID, Shopee, Grab, Xanh SM, "
    "YouTube, Bản đồ, bật đèn pin, đặt báo thức, kiểm tra lừa đảo, gọi điện, đọc tin nhắn."
)

model = WhisperModel(MODEL_DIR, device=DEVICE, compute_type=COMPUTE)
lock = threading.Lock()  # one decode at a time; the GPU is shared with other stacks
warmed_up = False
app = FastAPI(title="PhoWhisper OpenAI-compatible ASR")


def _warmup() -> None:
    global warmed_up
    t0 = time.perf_counter()
    silent = np.zeros(SAMPLE_RATE, dtype=np.float32)
    with lock:
        # 1) Warm up Silero VAD ONNX graph
        list(
            model.transcribe(
                silent,
                language="vi",
                beam_size=1,
                vad_filter=True,
                vad_parameters=VAD_PARAMETERS,
                condition_on_previous_text=False,
            )[0]
        )
        # 2) Warm up CTranslate2 CUDA encoder/decoder + Vietnamese prompt tokens
        list(
            model.transcribe(
                silent,
                language="vi",
                beam_size=1,
                best_of=1,
                temperature=0.0,
                without_timestamps=True,
                vad_filter=False,
                condition_on_previous_text=False,
                initial_prompt=DEFAULT_VI_PROMPT,
            )[0]
        )
    warmed_up = True
    log.info(
        "PhoWhisper + Silero VAD warmed up in %.1f ms (device=%s compute=%s)",
        (time.perf_counter() - t0) * 1000.0,
        DEVICE,
        COMPUTE,
    )


_warmup()


def _parse_riff_16k_mono_pcm16le(raw: bytes) -> Optional[np.ndarray]:
    """Zero-disk parser for RIFF WAVE 16 kHz mono PCM16LE; returns None for other formats."""
    n = len(raw)
    if n < 44 or raw[:4] != b"RIFF" or raw[8:12] != b"WAVE":
        return None
    offset = 12
    fmt_valid = False
    while offset + 8 <= n:
        chunk_id = raw[offset : offset + 4]
        chunk_size = struct.unpack_from("<I", raw, offset + 4)[0]
        body_start = offset + 8
        if chunk_id == b"fmt ":
            if chunk_size < 16 or body_start + 16 > n:
                return None
            audio_fmt, channels, sample_rate, _byte_rate, _block_align, bits = struct.unpack_from(
                "<HHIIHH", raw, body_start
            )
            if audio_fmt != 1 or channels != 1 or sample_rate != SAMPLE_RATE or bits != 16:
                return None
            fmt_valid = True
        elif chunk_id == b"data":
            if not fmt_valid:
                return None
            if chunk_size == 0xFFFFFFFF or body_start + chunk_size > n:
                data_end = n
            else:
                data_end = body_start + chunk_size
            byte_len = (data_end - body_start) & ~1
            if byte_len <= 0:
                return np.zeros(0, dtype=np.float32)
            pcm_i16 = np.frombuffer(memoryview(raw)[body_start : body_start + byte_len], dtype="<i2")
            return pcm_i16.astype(np.float32) * (1.0 / 32768.0)
        if chunk_size == 0xFFFFFFFF:
            return None
        next_offset = body_start + chunk_size + (chunk_size & 1)
        if next_offset <= offset:
            return None
        offset = next_offset
    return None


def check(auth: Optional[str]) -> None:
    if KEY and auth != f"Bearer {KEY}":
        raise HTTPException(401, "invalid api key")


@app.get("/health")
def health():
    return {
        "ok": True,
        "status": "ok",
        "device": DEVICE,
        "compute": COMPUTE,
        "warmed": warmed_up,
        "dsp": "pedalboard+noisereduce+silero_v6",
    }


@app.api_route("/v1", methods=["GET", "HEAD"])
def v1_root():
    return {"ok": True}


@app.get("/v1/models")
def models(authorization: str = Header(None)):
    check(authorization)
    return {"object": "list", "data": [{"id": "phowhisper-medium", "object": "model"}]}


@app.post("/v1/audio/transcriptions")
def transcribe(
    file: UploadFile = File(...),
    model_name: str = Form(None, alias="model"),
    language: str = Form("vi"),
    response_format: str = Form("json"),
    prompt: str = Form(None),
    authorization: str = Header(None),
):
    check(authorization)
    t0 = time.perf_counter()
    raw = file.file.read()
    lang = (language or "vi").strip() or "vi"
    resolved_prompt = (prompt or "").strip() or (
        DEFAULT_VI_PROMPT if lang.lower().startswith("vi") else None
    )

    audio = _parse_riff_16k_mono_pcm16le(raw)
    fast_path = audio is not None
    if audio is None:
        suffix = os.path.splitext(file.filename or "")[1] or ".wav"
        with tempfile.NamedTemporaryFile(suffix=suffix) as tmp:
            tmp.write(raw)
            tmp.flush()
            audio = decode_audio(tmp.name, sampling_rate=SAMPLE_RATE)

    audio, meta = enhance_stt_audio_16k(audio)
    if meta["silent"]:
        log.info("silent/sub-50ms audio fast-exit in %.2fms", (time.perf_counter() - t0) * 1000.0)
        if response_format == "text":
            return PlainTextResponse("")
        return {"text": ""}

    duration_s = len(audio) / float(SAMPLE_RATE)
    beam_size = 1 if duration_s <= 8.0 else 2

    with lock:
        segments, _info = model.transcribe(
            audio,
            language=lang,
            beam_size=beam_size,
            best_of=1,
            temperature=0.0,
            without_timestamps=True,
            vad_filter=True,
            vad_parameters=VAD_PARAMETERS,
            no_speech_threshold=0.50,
            compression_ratio_threshold=2.2,
            repetition_penalty=1.12,
            no_repeat_ngram_size=3,
            condition_on_previous_text=False,
            initial_prompt=resolved_prompt,
        )
        text = filter_vi_whisper_segments(segments)

    elapsed_ms = (time.perf_counter() - t0) * 1000.0
    log.info(
        "transcribed %.2fs audio in %.1fms (fast_riff=%s beam=%d): %s",
        duration_s,
        elapsed_ms,
        fast_path,
        beam_size,
        text,
    )
    if response_format == "text":
        return PlainTextResponse(text)
    return {"text": text}
