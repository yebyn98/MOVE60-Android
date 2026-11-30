#!/usr/bin/env bash
set -euo pipefail

# Targeted P06 verification on the same clean API 35 emulator.
# 1080px/540dpi=320dp, 2342px/540dpi≈694dp;
# 1080px/402dpi≈430dp, 2342px/402dpi≈932dp.
# This tests emulator UI only, not TalkBack or physical devices.
base="smoke-debug/p06-responsive"
mkdir -p "$base"
cleanup() {
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
  adb shell wm size reset >/dev/null 2>&1 || true
  adb shell wm density reset >/dev/null 2>&1 || true
}
trap cleanup EXIT

for config in "320-130 540 1.3" "320-150 540 1.5" "430-130 402 1.3" "430-150 402 1.5"; do
  read -r label density scale <<< "$config"
  folder="$base/$label"
  mkdir -p "$folder"
  echo "P06 responsive emulator: $label (1080x2342px, ${density}dpi, fontScale=${scale})"
  adb shell wm size 1080x2342
  adb shell wm density "$density"
  adb shell settings put system font_scale "$scale"
  sleep 3
  adb shell am force-stop com.move60.workout || true

  set +e
  timeout --signal=TERM --kill-after=15s "${P06_RESPONSIVE_TIMEOUT_SECONDS:-180}" \
    adb shell am instrument -w -r \
      -e class com.move60.workout.architecture.ComposeCardioInputTest \
      -e timeout_msec 45000 \
      com.move60.workout.test/com.move60.workout.Move60TestRunner \
      | tee "$folder/instrumentation.txt"
  status=${PIPESTATUS[0]}
  set -e

  if test "$status" -ne 0; then
    echo "P06 responsive $label: instrumentation exit $status" >&2
    exit "$status"
  fi
  grep -q '^OK (2 tests)' "$folder/instrumentation.txt"
  ! grep -q -E 'FAILURES!!!|INSTRUMENTATION_FAILED' "$folder/instrumentation.txt"

  for name in \
    compose-cardio-7-sheet-first-unrecorded.png \
    compose-cardio-8-sheet-model-unknown.png \
    compose-cardio-6-sheet-invalid-12a.png \
    compose-cardio-2-sheet-empty.png \
    compose-cardio-4-sheet-filled.png \
    compose-cardio-5-saved.png; do
    adb pull "/sdcard/Android/data/com.move60.workout/files/$name" "$folder/$name" >/dev/null
  done
  echo "PASS: P06 $label, two instrumentation tests and six actual screenshots"
done
echo "PASS: P06 320/430dp x 130/150% emulator matrix (4 configurations)"
