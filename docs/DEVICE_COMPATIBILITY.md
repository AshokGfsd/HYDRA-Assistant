# Device compatibility

Android 11+ (minSdk 30), target 34. Verified only in unit tests and CI; **no physical device has run v0.29 yet.**

| Feature | Requirement | Expected compatibility |
|---|---|---|
| Wake word and commands | Microphone | All |
| Screen control | Shizuku 13+, started with wireless debugging (Android 11+) | Most phones. Some OEMs (MIUI/HyperOS) need "USB debugging (security settings)" for `input` events. |
| Typing | `input text` | ASCII only; Tamil script not supported by this mechanism. |
| Calculators | Google, AOSP, Xiaomi (IDs); Samsung, Oppo/Realme, OnePlus, vivo (labels) | Use Agent → Check setup to see which keys are found. |
| YouTube | Official app | Layout changes may need updated labels. |
