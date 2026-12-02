# HYDRA Assistant v0.2

Native Kotlin Android 11+ assistant with bundled offline English Vosk speech recognition. No accessibility service or screen-content access.

- Code A: lock via explicitly enabled Android Device Admin (force-lock only). Disable admin in HYDRA before uninstalling.
- Code B: mobile data via user-authorized Shizuku; locked-screen use disabled by default.
- Code C: posts a manual hotspot request; open HYDRA and tap Open hotspot settings, then toggle in system UI. No automatic hotspot toggle.
- Start listening with microphone permission; foreground notification includes a stop action. Voice is not authentication.

Download the latest successful workflow artifact HYDRA-APK-v0.2 from Actions, extract, and install the debug APK. Keep Play Protect enabled. If installation is blocked, do not override the warning; report it. Device functionality and installation are not yet verified. CI debug signing is not production signing; a persistent, securely managed release key is required for reliable upgrades.
