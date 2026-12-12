# Security model

- **The model has no authority.** It returns JSON constrained by a schema; the server validates it; the phone validates it again against `ActionRegistry`. Unknown tools, bad arguments or wrong order are rejected.
- **Risk-based authorization.** READ and REVERSIBLE plans run when explicitly requested. Any SENSITIVE step (acting inside another app, drafts, dialing, sharing) shows the exact steps and waits for approval (60 s expiry, cancellable, one plan only).
- **Narrow privileged surface.** The Shizuku service accepts five fixed methods. It runs only `dumpsys window windows`, `uiautomator dump`, and `input tap|swipe|text|keyevent` with validated numbers, a whitelisted character set and five whitelisted key codes. It checks the caller's UID. No shell strings, no arbitrary commands.
- **Refused screens.** Password fields, OTP/PIN/CVV/card/recovery-phrase fields, payment and banking apps (GPay, Paytm, PhonePe, BHIM, Amazon Shopping), System UI and HYDRA itself.
- **Refused targets.** Pay, buy, purchase, checkout, subscribe, donate, send, post, delete, remove, uninstall, install, erase, reset, format, sign out, transfer.
- **No repeats.** A step whose outcome is uncertain stops the plan. Only read-only steps are retried.
- **Emergency stop.** Stop HYDRA (button, tile, "stop hydra", "cancel action") cancels the plan and tells the Shizuku service to stop before its next action.
- **Privacy.** Screen dumps live in memory only; temp files in `/data/local/tmp` are deleted immediately. The execution history keeps tool names and outcomes, not screen text or message bodies. Follow-up context keeps app/media names only.
- **Untrusted content.** Screen text is never treated as instructions.
