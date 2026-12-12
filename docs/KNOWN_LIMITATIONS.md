# Known limitations (v0.29)

- No physical-device testing yet for screen control, the redesign or the overlays.
- Typing supports 100 ASCII characters; Tamil/Unicode typing would need an IME or accessibility, which this build does not use.
- Long press, drag, and horizontal pickers are not registered actions.
- Screen observation uses `uiautomator dump` (about 0.5–2 s per read). Each screen step takes 2–4 s.
- WebViews, games and canvas-drawn apps expose little or no hierarchy; HYDRA will report it can't find elements rather than guess coordinates.
- `play_result` picks the top full match in the app's own ranking; it asks only when partial matches tie.
- Model benchmarks for v0.29 have not been run (no Instabox access from the build environment).
- Mobile data and hotspot cannot be toggled by apps on Android; HYDRA opens the settings page.
- Visual element grounding (icons without labels) is not implemented; unlabeled icons cannot be tapped.
