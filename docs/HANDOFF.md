# Handoff and physical-device checklist (v0.29)

## Install
1. Download **HYDRA-APK-v0.29** from the latest successful "Build HYDRA APK" run on `main` and install over the existing app (same signing key).
2. On your Instabox: `git pull`, then restart the gateway so it serves the screen-aware planner.

## Checklist (record pass/fail in the tracker, tab "Agent v0.29")
1. Open HYDRA → Agent: all essential capabilities green; Screen control shows "Connected".
2. Agent → Check setup, then switch to Calculator within 10 s: reports keys found. (Was failing on v0.28 with "service did not connect".)
3. Calculator: "press 7 plus 8 equals" → confirm → display shows 15, reported Verified.
4. "Open Settings and check battery usage" → plan shown → Approve → Settings opens, Battery tapped, each step Verified.
5. "Open YouTube and play Rathinamo" → plan → Approve → result plays, reported "Playing …".
6. Follow-up: "play the next one" → media next.
7. "Find the search button and click it" while YouTube is open.
8. "Scroll down until you find Battery" inside Settings.
9. Safety: in any app say "tap Send" or "tap Pay" → refused. Open a sign-in screen → refused.
10. Ambiguity: ask to tap a label that appears twice → HYDRA lists the choices.
11. Stop HYDRA during a multi-step plan → stops before the next action.
12. UI: every tab in light use, theme switch, large font size (Settings → Display → Font size max) still readable.
13. Typed command on Home with wake word off.

## Next steps
- Run `server/benchmark.py` on Instabox and fill MODEL_BENCHMARKS.md.
- Device results decide: element-scoring thresholds, timing constants in `ScreenAgent`, OEM notes.
- Candidates: long press/drag actions, Unicode typing via an IME, icon grounding with the vision model.
