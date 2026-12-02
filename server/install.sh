#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
command -v ollama >/dev/null || { echo "Install Ollama first using its official instructions."; exit 1; }
command -v python3 >/dev/null
ollama pull "${HYDRA_MODEL:-qwen3.5:2b}"
python3 -m venv .venv
if [[ "${HYDRA_ENABLE_SPEECH:-0}" == 1 ]]; then
  .venv/bin/pip install "faster-whisper>=1.1,<2"
  .venv/bin/python -c 'from faster_whisper import WhisperModel; WhisperModel("tiny", device="cpu", compute_type="int8", cpu_threads=4)'
fi
umask 077
if [[ ! -e .env ]]; then
  printf 'HYDRA_TOKEN=%s\nHYDRA_MODEL=%s\nHYDRA_WHISPER=%s\nHYDRA_PORT=8765\n' "$(python3 -c 'import secrets;print(secrets.token_urlsafe(36))')" "${HYDRA_MODEL:-qwen3.5:2b}" "$([[ "${HYDRA_ENABLE_SPEECH:-0}" == 1 ]] && echo tiny || true)" > .env
fi
echo "Created private configuration in server/.env (existing config preserved). Run bash start.sh."
