# Neural speech (Indic Parler-TTS) — v0.31

## What ships in this change
- Gateway `POST /v1/tts` (bearer token, JSON `{"text","language"}`, returns `audio/wav`). Disabled (503) unless `HYDRA_TTS_ENABLED=1`.
- `server/tts.py`: text normalisation, Tamil-script language choice, sentence splitting, WAV encoding, a bounded in-memory LRU cache (no disk persistence), and a lazy CPU-only Parler backend.
- Gateway `/v1/health` reports `"tts": true|false`.
- App: Voice tab → Spoken replies → "Android voice" or "Neural voice (your gateway)". Neural audio replaces the Android synthesis step, so the existing playback and voice animation are reused. Any failure (offline, busy, too large, non-WAV) falls back to Android TTS.

## Model status (verified)
- **Verba-TTS-Indic-Zero**: the official page gives no weights, repository, licence or self-hosting path. Not used.
- **ai4bharat/indic-parler-tts** (Apache-2.0, about 0.9B parameters): the selected model. Its public Hugging Face host was **not reachable from the build workspace** (HTTP 403), so it has not been downloaded or run here.

## Enable on Instabox
1. `pip install -r server/requirements-tts.txt` (CPU torch).
2. Confirm the host can reach huggingface.co, or pre-download the model.
3. Set `HYDRA_TTS_ENABLED=1` and optionally `HYDRA_TTS_MODEL`, `HYDRA_TTS_THREADS=2`.
4. Restart the gateway, then check `/v1/health`.

## Known limits
- Tanglish (romanised Tamil) is spoken with the English voice. Parler expects native script.
- Voice selection, pitch and speed are fixed in `VOICES` for now; the settings UI does not expose them yet.
- Concurrency: the gateway's single inference lock is shared, so TTS returns 429 while Ollama or Whisper is running. The app then falls back to Android voice.

## Still to do (needs the model host and a device)
- Latency, CPU/RAM and naturalness benchmarks (Tamil, English, Tanglish) on the 4-vCPU Instabox.
- Settings: voice preview, latency readout, connection status, speed/pitch.
- Physical-device checks: neural playback, interruption, microphone handover, fallback when the gateway is off.
