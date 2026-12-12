# Test report (v0.29)

| Level | What | Result |
|---|---|---|
| Unit (JVM, CI and local) | Plan validation, registry, risk review, calculator parser/runner, uiautomator parser (incl. XXE, limits, duplicates), element selection and scoring, closed-loop screen actions against a simulated video app (search → type → results → play), refused targets and screens, scroll-until-found, ambiguity, status/capability logic, overlay wording | Pass (local: 64 pure tests; CI runs the full suite) |
| Server unit | Plan schema/validation with and without screen tools, ordering, 6-step limit, fast media path, capability-dependent prompt | Pass (46 tests; chess test needs python-chess, unchanged) |
| Screenshot (Robolectric + Roborazzi in CI) | Home (ready, approval, running, setup), Agent, Voice, Settings, Azure and Crimson themes | Rendered and reviewed |
| CI build | Debug + signed release APK | See STATUS.md |
| Physical device | Everything on a real phone | **Not yet done** — see HANDOFF.md checklist |

Not covered automatically: real `uiautomator`/`input` behaviour, OEM differences, battery and memory use, inference latency on Instabox.
