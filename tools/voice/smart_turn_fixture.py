"""Golden fixtures for WhisperFeaturesTest / SmartTurnTest (app/src/test/resources/smart-turn).

Builds two clips from one 16 kHz mono 16-bit WAV and writes, for each, the raw samples
(`<name>.pcm`, int16 little-endian) and the Smart Turn v3 input features exactly as
pipecat-ai/smart-turn `inference.py` makes them (`<name>.features.f32`, float32
little-endian, 80 x 800, [mel][frame]):
  short - the first 1.5 s (padded with zeros at the front to 8 s)
  long  - the recording repeated with 0.3 s gaps up to 9 s (only the last 8 s are used)
With --model it also prints the model's chance that the turn is over, for SmartTurnTest.

Run on the laptop in a throwaway venv (numpy, transformers; onnxruntime for --model):
  python3 -I tools/voice/smart_turn_fixture.py app/src/androidTest/assets/ondevice/en-weather.wav \
      app/src/test/resources/smart-turn [--model smart-turn-v3.onnx]
"""
import argparse
import os
import wave

import numpy as np
from transformers import WhisperFeatureExtractor

RATE = 16000
SECONDS = 8


def read_wav(path):
    with wave.open(path) as w:
        assert w.getnchannels() == 1 and w.getsampwidth() == 2 and w.getframerate() == RATE, path
        return np.frombuffer(w.readframes(w.getnframes()), dtype="<i2")


def last_seconds(audio):
    """truncate_audio_to_last_n_seconds from smart-turn audio_utils.py: keep the end, pad zeros in front."""
    n = SECONDS * RATE
    if len(audio) > n:
        return audio[-n:]
    return np.pad(audio, (n - len(audio), 0))


def features(pcm):
    audio = last_seconds(pcm.astype(np.float32) / 32768.0)
    out = WhisperFeatureExtractor(chunk_length=SECONDS)(
        audio, sampling_rate=RATE, return_tensors="np", padding="max_length",
        max_length=SECONDS * RATE, truncation=True, do_normalize=True,
    )
    return out.input_features.astype(np.float32)  # [1, 80, 800]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("wav")
    ap.add_argument("out")
    ap.add_argument("--model")
    args = ap.parse_args()
    src = read_wav(args.wav)
    gap = np.zeros(int(0.3 * RATE), dtype="<i2")
    long = src
    while len(long) < 9 * RATE:
        long = np.concatenate([long, gap, src])
    clips = {"short": src[: int(1.5 * RATE)], "long": long[: 9 * RATE]}
    session = None
    if args.model:
        import onnxruntime as ort
        session = ort.InferenceSession(args.model)
    os.makedirs(args.out, exist_ok=True)
    for name, pcm in clips.items():
        feats = features(pcm)
        assert feats.shape == (1, 80, 800), feats.shape
        pcm.astype("<i2").tofile(os.path.join(args.out, name + ".pcm"))
        feats.astype("<f4").tofile(os.path.join(args.out, name + ".features.f32"))
        line = f"{name}: {len(pcm) / RATE:.2f} s"
        if session:
            line += f", end chance {session.run(None, {'input_features': feats})[0].item():.6f}"
        print(line)


if __name__ == "__main__":
    main()
