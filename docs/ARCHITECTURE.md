# HYDRA architecture (v0.29)

HYDRA is a closed-loop Android agent. The language model only proposes structured plans; deterministic code on the phone validates, executes and verifies every step.

```
Voice / typed input
  → Wake word (Vosk, on device) → command speech (Vosk / Android / Whisper on Instabox)
  → CommandParser (fixed local commands, calculator and YouTube touch phrases)
  → AiRouter
       ├─ local answers (time, battery, screen reading, app launch)
       ├─ /v1/route  (chat vs action vs clarify)          ── Instabox gateway
       └─ /v1/plan   (schema-constrained plan, ≤6 steps) ── Instabox gateway
  → AgentPolicy.validate (ActionRegistry: tools, args, order)
  → Risk gate: READ/REVERSIBLE run now · SENSITIVE shown for approval
  → ExecutionEngine: preflight all steps → run one at a time → continue only on VERIFIED
       └─ AgentTools → Android APIs, intents, or ShizukuTouch.screen()
                         └─ Shizuku user service (shell uid) → ScreenAgent
                              observe (uiautomator dump + focus) → select element
                              → act once (input tap/swipe/text/keyevent) → observe again
  → Execution report (tool, outcome, attempts; no screen text) → UI / overlay / voice reply
```

## Key modules
| Module | Role |
|---|---|
| `ActionRegistry.kt` | One entry per tool: arguments, risk, position in a plan, capabilities needed, how it is verified, retries. |
| `AgentPlan.kt` (`AgentPolicy`) | Validates AI plans against the registry. |
| `ExecutionEngine.kt` | Preflight, sequential execution, stop on first unverified step, no replay of uncertain actions. |
| `ScreenAgent.kt` | `ScreenPolicy` (refused screens/targets, typeable text), `ElementSelector` (confidence scoring, ambiguity), `ScreenAgent` (observe/act/verify for tap, scroll, type, back, home, play_result). Pure Kotlin, unit-tested with simulated apps. |
| `TouchScreen.kt`, `TouchRunner.kt` | uiautomator XML parser (parents, states, limits, XXE-safe), calculator key sequences. |
| `ShizukuCalculatorService.kt` | Runs in the Shizuku shell process. Fixed commands only: `dumpsys window`, `uiautomator dump`, `input tap/swipe/text/keyevent` with validated arguments. |
| `ShizukuTouch.kt` | Binds the service, cancellation, confirmation flow for direct touch phrases. |
| `AgentStatus.kt` | Real assistant/task states shared by the app and both overlays. |
| `Capabilities.kt` | Central capability and permission checklist. |
| `HydraDesign.kt`, `HydraScreens.kt` | Design system and the four screens, driven by the `HydraUi` interface. |
| `server/gateway.py` | Authenticated gateway: route, plan (screen tools only when the phone reports Shizuku), vision, speech, chess. |

## Design principles
- The model never touches the device. Every step goes through the registry, policy and verification.
- One observation before and after every consequential screen action; stale coordinates are never reused.
- Never repeat an action whose outcome is uncertain (messages, calls, taps).
- Screen content is data, never instructions.
