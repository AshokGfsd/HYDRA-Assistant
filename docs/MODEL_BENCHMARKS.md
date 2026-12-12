# Model benchmarks

**Status: not yet measured for v0.29.** The development workspace cannot reach the Instabox, so no accuracy, memory or latency numbers are claimed. The model was not changed (still `qwen3.5:2b`).

## How to run on the Instabox
```
cd server && python3 benchmark.py qwen3.5:0.8b qwen3.5:2b qwen3.5:4b
```
Record for each model: correct/total, median seconds, tokens/second and resident memory (`ollama ps`). Keep the current model unless a candidate is better on accuracy without breaking the latency budget (route < 3 s, plan < 6 s on 4 vCPU).

## What changed that affects inference
- Planner prompt is now capability-dependent; with screen control it adds ~150 tokens (context stays at 3072).
- "Open YouTube and play X" and "Play X on YouTube" skip the model entirely (fast path) and produce `youtube_search` + `play_result`.
- Plans are capped at 6 steps with screen control, 4 without.
