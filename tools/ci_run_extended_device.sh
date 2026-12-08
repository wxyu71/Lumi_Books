#!/usr/bin/env bash
# android-emulator-runner invokes script commands through POSIX sh.
# Keep Bash control flow in this checked script, invoked explicitly with bash.
set -euo pipefail

export LUMI_DEVICE_EXTENDED=1
bash tools/ci_run_device_smoke.sh

# Only the manually selected API 36 phone lane sets this flag.
if [[ "${LUMI_RUN_MACROBENCHMARK:-0}" == "1" ]]; then
  # Macrobenchmark has a separate variant and complete graph.
  unset LUMI_CI_PREBUILT_APKS
  timeout --signal=TERM --kill-after=30s 40m \
    ./gradlew --no-daemon --console=plain --stacktrace :benchmark:connectedBenchmarkAndroidTest \
    -Pandroid.testInstrumentationRunnerArguments.class=com.huangder.lumibooks.benchmark.ReaderMacrobenchmark
fi
