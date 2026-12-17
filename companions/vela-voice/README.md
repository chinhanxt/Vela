# Vela Voice Companion (PhoWhisper 16 kHz Denoiser & VieNeu 48 kHz Broadcast Mastering)

Bộ máy xử lý tín hiệu âm thanh (DSP) phía máy chủ đi kèm ứng dụng Android **Vela**:

- `audio_dsp_pipeline.py`:
  - Khử nhiễu giọng nói tiếng Việt 16 kHz cho PhoWhisper (`pedalboard` 85 Hz HPF + 7.6 kHz LPF + `noisereduce` stationary spectral gate + presence shelf + compressor + brickwall limiter) cùng bộ lọc chống ảo giác YouTube của Whisper tiếng Việt.
  - Chuẩn hóa văn bản tiếng Việt trước khi đọc TTS (`150k`, `1.5tr`, ngày giờ, phần trăm, đơn vị đo) và chuỗi Broadcast Mastering 48 kHz thời gian thực (`StreamingVoiceMaster48k`, `-16 LUFS`, `-1.2 dBTP`, tùy chọn `OnnxDenoiser` từ `resemble-enhance`, `flush_tail()` chống tiếng bụp cuối câu).
- `asr_server.py`: Máy chủ FastAPI tương thích OpenAI `/v1/audio/transcriptions` chạy `PhoWhisper-medium` (CTranslate2 + Silero VAD v6) trên cổng `8811`.
- `vieneu_broadcast_48k.patch`: Bản vá tích hợp `StreamingVoiceMaster48k`, `normalize_vi_tts_text`, `flush_tail()` và endpoint kiểm tra kết nối nhanh `/v1` vào `apps/openai_speech.py` của `VieNeu-TTS` (cổng `8812`).
- `test_audio_mastering.py`: Bộ kiểm thử tự động đo SNR khử ồn, độ to chuẩn phát thanh ITU-R BS.1770-4 LUFS, độ trễ xử lý mỗi gói streaming và lọc ảo giác tiếng Việt.

## Chạy kiểm thử DSP

```bash
python3 companions/vela-voice/test_audio_mastering.py
```

## Áp bản vá Broadcast Mastering 48 kHz cho VieNeu-TTS

```bash
git clone https://github.com/pnnbao-ump/VieNeu-TTS.git companions/vela-voice/VieNeu-TTS
git -C companions/vela-voice/VieNeu-TTS apply ../vieneu_broadcast_48k.patch
```

## Khởi chạy máy chủ ASR PhoWhisper (cổng 8811)

```bash
export ASR_MODEL=/path/to/phowhisper-medium-ct2
export VOICE_API_KEY=your_local_key
uvicorn asr_server:app --app-dir companions/vela-voice --host 0.0.0.0 --port 8811
```
