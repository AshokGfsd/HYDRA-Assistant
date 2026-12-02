# HYDRA Assistant v0.12

Native Android assistant for Android 11+. No Shizuku, Developer Options, ADB, wireless debugging or root. Select HYDRA as default assistant and explicitly enable Hey Hydra. Wait for microphone ready. Android may suspend screen-off software wake listening; default pauses when display turns off. No OEM hardware wake-word enrollment or privileged network toggling is assumed.

## Actions
- Code A: screen lock after granting Device Admin (force-lock only).
- Code B / C: open Android Internet / hotspot settings; user changes the switch. Notifications are a fallback.
- Flashlight (camera permission), media volume, battery, time and date: local.
- Emergency stop: stops mic, clears opt-in and dismisses assistant. Quick Settings tile remains available.
- AI requests: schema-constrained intent suggestions are allowlisted; device actions require explicit confirmation within 30 seconds. No arbitrary shell or external tool execution.

## Instabox AI
Run on your server, not on Android:

```bash
git clone https://github.com/AshokGfsd/HYDRA-Assistant.git
cd HYDRA-Assistant/server
bash install.sh
bash start.sh
```

For optional Tamil/English speech transcription use `HYDRA_ENABLE_SPEECH=1 bash install.sh` on first install. If an existing .env was preserved, set HYDRA_WHISPER=tiny manually after installing the dependency. The gateway binds only to 127.0.0.1:8765. Keep Ollama on localhost. Use an authenticated HTTPS reverse proxy or private Tailscale Serve (phone must be connected to the same tailnet): `tailscale serve --bg 8765`. Check current Serve configuration first to avoid replacing an existing service. Configure HYDRA with the resulting HTTPS URL and the token in server/.env; never commit or publicly share that token. The app stores it with Android Keystore encryption. Test connection before enabling AI. No real server deployment is performed by CI.

Model: qwen3.5:2b by default, thinking disabled, 2048 context, 180 output tokens, 4 threads, JSON schema. Run `python3 benchmark.py qwen3.5:0.8b qwen3.5:2b qwen3.5:4b` after pulling candidates. Actual latency and accuracy require measurement on your hardware.

Wake recognition stays on device. AI-enabled local free-form ASR is English Vosk; optional server speech sends only a bounded post-wake utterance (up to 8 seconds) to your configured gateway for multilingual faster-whisper CPU int8. Turn that option off for offline recognition. Speech model quality and code-switching accuracy vary. No microphone recordings persisted. TTS locally synthesizes a temporary WAV and deletes it after playback; local Tamil/English voices must be installed.

## Build and verification
GitHub Actions runs Kotlin unit tests and assembles a signed debug APK. Physical testing is required for wake recognition, system assistant window, audio synchronization, permissions and battery. Server integration requires an actual reachable HTTPS endpoint and token.

## v0.8
Explicit open/launch requests resolve exact installed launcher names locally (including common Tamil/Tanglish aliases). Native launch requests do not consult the AI. Remote speech uses adaptive onset, short pre-roll, longer silence endpointing and filtered server transcription. For better Tamil quality try HYDRA_WHISPER=base after downloading it; benchmark latency. Existing Instabox HTTPS port forwarding can replace Tailscale if reachable and authenticated. Keep the raw Ollama port private. Wake-word performance and app-launch behavior require device validation; voice playback does not support hands-free interruption, but tapping Interrupt does.

## v0.9 speech engine selection
Choose Android system (provider may use cloud), Android on-device (Android 12+ and installed models), Instabox Whisper, or offline Vosk in Speech recognition settings. Existing installations retain their old server/Vosk choice until explicitly changed. Select English India, Tamil India, or optional Android 14+ provider-dependent language switching. Save and re-enable Hey Hydra. Say the wake phrase separately, then wait until the command microphone is ready. Native recognition releases Vosk's microphone before each session and returns to wake listening on completion/error. Native visualizations use the provider's actual RMS callbacks (no FFT audio samples supplied); Whisper/Vosk retain PCM frequency analysis. Speech test only prevents recognized voice commands from executing and shows transcript/optional provider confidence. Test mode is not a global device safety lock; typed dashboard actions are independent. Server hotwords require a current faster-whisper package. Keep v0.8 backup. No device performance claimed.

## v0.10 agent milestone
Update the gateway with git pull and systemctl restart hydra-ai. The new /v1/plan endpoint produces bounded ordered tool plans. Android independently validates at most four steps and requires explicit confirmation; foreground actions must be last. Volume is read back; launch/search/media requests are dispatch-only, never represented as verified UI outcomes. SMS draft and dialer require final user action, exact contact lookup is optional and local. No message sending permission. Enable on-demand screen text inspection to ask what is on my screen; Android AssistStructure only, no screenshot, no OCR, no arbitrary clicks, no stored screen data or server upload. Screen structures may be empty or stale/unavailable on protected apps. Read only requested visible non-editable labels; this is not pixel-level visual understanding. Agent context is limited to previous tool type for five minutes. No autonomous accessibility, no arbitrary shell, no Developer Options. Physical tests required. Existing /v1/intent remains for older APKs.

## v0.11 Core Studio UI
Native dashboard with Core / Voice / Agent / Settings navigation. Neural, Azure and Crimson theme selection persists on-device and applies to the assistant overlay. The HTML reference is adapted into native Canvas particle and metallic renderers rather than running its browser demo or simulated sound envelope. Speech settings, gateway credentials, native actions and confirmations remain unchanged. Reduced motion, voice response and screen-edge glow options are appearance preferences. No server changes required. Physical rendering and battery tests remain necessary.

## v0.12 voice intelligence
Voice settings: select wake phrase (Hey Hydra, Hey Assistant or both), focused phrase decoder or full English Vosk flexible decoder, and optional bounded follow-up conversation. Wake recognition remains offline; a final exact match is required. Vosk word confidence is an estimate, not a calibrated probability. Say the wake phrase separately and wait for listening status. Live voice diagnostics shows wake transcript and confidence. Follow-up mode is off by default, limited to four commands and a 60-second session, requires an unlocked visible assistant panel and ends on no speech, pending authorization, settings navigation, screen-off or close. End conversation or tap End to stop the session. Android one-shot recognition releases Vosk audio, retries microphone-busy/audio errors once and returns to wake mode after completion. No continuous cloud dictation, no hands-free interruption during playback, no hardware hotword guarantee. No server upgrade needed. Physical device regression tests remain necessary.

## v0.13 Visual intelligence
Agent → Capture screen or voice 'scan screen' starts fresh Android MediaProjection consent. Choose the desired app or full screen, return to the target, and capture one frame after three seconds. Capture stops immediately and review is available via notification or Agent → Open Vision review. Wake service stops during capture. Screen images are memory-only, cleared on leaving review or after two minutes. No screenshot file or automatic upload. Local bundled ML Kit OCR supports Latin script, not Tamil script. Instabox image analysis requires a second explicit approval after viewing the capture. Protected content remains blocked by Android; black frames are rejected. Add HYDRA_VISION_ENABLED=1 and optionally HYDRA_VISION_MODEL=qwen3.5:2b to server .env, then restart hydra-ai. /v1/vision validates JPEG size/dimensions and returns read-only text. Actual capture compatibility and model latency need device/server tests. No general autonomous UI gestures added.

## v0.14 Verified execution
Approved plans preflight all targets and permissions before any mutation. Distinguish verified, dispatched, manual, failed, unknown, skipped, ready and running. Volume read-back is polled without repeating the adjustment. Torch uses Android TorchCallback; lock reads keyguard state. Read-only battery/time/date failures may retry once; mutating requests are never automatically replayed. Intent fallback is still limited to dispatch failure. Any unverified intermediate action stops the remaining plan. Agent workspace shows ephemeral sanitized receipts; no recipient, message or screen contents stored in the ledger. Existing server API unchanged. Native shortcuts are not routed through this approved-plan ledger. No independent foreground-app verification or arbitrary UI replanning; device tests required.

## v0.15 Media & communication
Optional Android notification access enables targeted MediaSession controls for a single active player or uniquely playing session. Supported play/pause/next/previous actions are verified by reported state or changed track identity when available. Ambiguous sessions and unsupported controls fail without sending global media keys. Exact local voice commands work after wake. Now-playing metadata and optional active notification counts are processed locally; no notification text, titles, actions or background history collected. Revoke access in Android settings. WhatsApp drafts use an installed WhatsApp edition and full international +country-code number; no guessing country code, no browser fallback, no automatic Send. If both WhatsApp editions are installed, choose manually. Update server for whatsapp_draft and media_previous plans. Device/player compatibility and speech accuracy require physical tests.

## v0.16 Supported application interaction
Agent plans now support app_search (only apps advertising ACTION_SEARCH), map_search (geo URI), app_settings, share_draft (system chooser), calendar_draft (title only, user supplies date/time and saves). Each route preflights compatible exported activity handlers, keeps foreground action last and reports dispatch/manual rather than claiming verified UI outcomes. Update gateway for new tools. Screen control inspection uses fresh local AssistStructure, reports labeled controls and enabled/checked state and supports 'find Search on my screen'. Duplicate matching nodes are not guessed. Labels are conservatively filtered but may still be private; no tree upload or retained snapshot. No AccessibilityService, arbitrary taps, swipes, automatic form submission or generic screen control. Real-device compatibility remains to be tested.
