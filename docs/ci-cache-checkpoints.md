# CI cache checkpoints

This draft is stacked on the current Beta 4 test-fix PR; it must not be merged ahead of its green acceptance.

- Dependency and local Gradle task-output caches are separate. The output key rolls by run, attempt, job and matrix index. Gradle checks task inputs; failed tasks are not cached as successful outputs. The first v2 run may be cold.
- Only main and same-repository PR runs write caches. GitHub PR cache scope remains isolated. Do not cache signing keys, credentials or whole workspaces.
- Build the debug application and instrumentation APKs together; share their exact same-run files, metadata and checksums between API 33 and 35. AGP's connected tests, JUnit results, screenshots, logcat and original test selection remain required. No cross-run artifact fallback.
- A missing/changed checkpoint fails closed. Validate AGP's package-task exclusions on both APIs before merging; if AGP needs additional generated inputs, fix the checkpoint rather than skipping tests.
- For a transient device failure, rerun failed jobs on the same run while the 7-day checkpoint exists. Rerun all jobs if it expires. New commits require fresh build/test evidence.
- Measure cold and warm wall time, cache download/upload, FROM-CACHE/executed counts, and cache churn. Check Actions cache inventory against the default 10 GB repository cap. Tune retention/key churn before adding SDK/AVD snapshots. Configuration cache and JVM sharding are separate experiments; do not relax the current required checks.

The temporary pull_request target `fix/ci-launcher-anr-input-focus` enables CI for this stacked draft. Remove it when retargeting to main after #8 integrates. No branch other than main can publish.
