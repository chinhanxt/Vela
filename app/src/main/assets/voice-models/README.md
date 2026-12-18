# voice-models

Mô hình nhỏ đi kèm APK (không tải về sau).

| File | Nguồn | Giấy phép | SHA-256 | Cỡ |
|---|---|---|---|---|
| `smart-turn-v3.onnx` | pipecat-ai Smart Turn v3.2, bản CPU int8: https://huggingface.co/pipecat-ai/smart-turn-v3/resolve/main/smart-turn-v3.2-cpu.onnx (repo HF commit `f766f81d3cfdf7737ac64aad813d91bbfd56bf93`; tên gốc `smart-turn-v3.2-cpu.onnx`, đổi tên, không sửa nội dung). Mã suy luận: https://github.com/pipecat-ai/smart-turn (`inference.py`, commit `4e12f2bbef04e47c348836f57100885f6973a5ae`) | BSD-2-Clause, Copyright (c) 2024–2025, Daily | `2bb026316b14a660486a75b1733cd3fbab8c2fd0314dc9af7be49f8cca967e4f` | 8,679,182 B |
| `silero-vad.int8.onnx` | xem `licenses/THIRD_PARTY_NOTICES.md` (Silero VAD) | MIT | `c36d490aff5ab924ca6c7aeec4d8f6bd3d22db6fa17611b9c5b17eae58ac3a20` | ~213 KB |

`smart-turn-v3.onnx`: vào `input_features` float `[1, 80, 800]` (đặc trưng Whisper của 8 s cuối, xem `voice/turn/WhisperFeatures.kt`), ra xác suất (sigmoid) người nói đã nói xong. Chạy bằng onnxruntime-android (`voice/turn/SmartTurn.kt`).

Kiểm tra: `sha256sum app/src/main/assets/voice-models/*.onnx`
