#!/usr/bin/env bash
# Retry only transient dependency/network failures; never ignore a compile or test failure.
set -euo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3; do
  if gradle --no-daemon "$@" 2>&1 | tee "$log"; then
    exit 0
  fi
  if [ "$attempt" -eq 3 ] || ! grep -Eq 'Received status code (429|502|503|504)|Read timed out|Connection reset|Connect timed out' "$log"; then
    exit 1
  fi
  echo "::warning::Transient repository/network error; retrying Gradle build ($attempt/3)."
  sleep $((attempt * 30))
done
exit 1
