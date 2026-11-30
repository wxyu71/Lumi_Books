# CI cache checkpoints

This draft is stacked on the current Beta 4 test-fix PR; it must not be merged ahead of its green acceptance.

- Dependency and local Gradle task-output caches are separate. The output key rolls by run, attempt, job and matrix index. Gradle checks task inputs; failed tasks are not cached as successful outputs. The first v2 run may be cold.
- Only main and same-repository PR runs write caches. GitHub PR cache scope remains isolated. Do not cache signing keys, credentials or whole workspaces.
- Build debug application and instrumentation APKs together in the APK job to warm cacheable Gradle outputs. Device jobs prefer that same-attempt cache snapshot and execute their full AGP assembly graph before emulator boot. Checkpoint their successful task outputs before running device tests; AGP connected tests, JUnit reports, screenshots, logcat and original test selection remain required.
- Run #263 attempt 2 proved raw APK artifact transfer and digest verification worked, but AGP rejected excluding `packageDebugAndroidTest`: its output Provider requires the producing task to complete. Remove the incompatible exclusions and redundant 353 MB artifact transfer; do not cache task execution history or bypass AGP. Prebuilt APK execution is a future experiment requiring a supported runner and equivalent reporting/coverage.
- For a transient device failure, rerun failed jobs on the same run; cache restore falls back to earlier attempts or compatible snapshots. New commits require fresh build/test evidence.
- Measured #263: JVM compilation 4m38s cold / 20s warm, 8/70 vs 53/70 tasks FROM-CACHE. Full suite passed on attempt 2. Device runtime not yet validated after the fix.
- Measure cold and warm wall time, cache download/upload, FROM-CACHE/executed counts, and cache churn. Check Actions cache inventory against the default 10 GB repository cap. Tune retention/key churn before adding SDK/AVD snapshots. Configuration cache and JVM sharding are separate experiments; do not relax the current required checks.

The temporary pull_request target `fix/ci-launcher-anr-input-focus` enables CI for this stacked draft. Remove it when retargeting to main after #8 integrates. No branch other than main can publish.
