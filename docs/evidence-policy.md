# Screenshot and test-evidence policy

Requested by Anya on 2026-11-30 for the Bundle Mods batch. This policy applies to this repository and its existing isolated branch. The user separately authorized the isolated public source push and free hosted checks. Local execution, paid runners, live/TEST installation, merges, releases and visibility changes remain excluded.

## Current evidence inventory

The initial inventory after the screenshot request found **zero GitHub Actions runs and no existing local PNG/JPEG/WebP captures**. No screenshot or test result predates the first authorized hosted run. Subsequent evidence is linked by exact run and source commit in its manifest.

## One named artifact per hosted verification batch

The existing free hosted workflow is configured to upload exactly one consolidated artifact:

`loot-recipe-manager-evidence-<run_id>-attempt-<run_attempt>`

Its contents are allowlisted:

- `screenshots/in-game/`: original PNGs from a disposable generated-world client run using authoritative server views.
- `screenshots/layout-demo/`: original PNGs from the separately labelled synthetic layout demo, which opens no world.
- `results/` and `logs/`: scope-specific result files and logs, including the headless checks.
- `candidate-jar/`: the production JAR built from the same commit, with exact byte count and SHA-256 in the manifest.
- `manifest.json`: artifact name, tested source commit, exact Actions run/attempt, per-stage outcome, scenario metadata, screenshot hashes and scope limitations.
- `README.md`: human-readable scenario/capture index.
- `SHA256SUMS.txt`: checksums for the complete bundle.

The test launches use development classpaths from the recorded source commit. A candidate JAR hash links the packaging output to that commit; it does not imply that the binary JAR itself was launched. Only report exact-JAR execution when an actual binary-launch check is added and passes.

## Separate scopes

| Check | Evidence | Required wording |
| --- | --- | --- |
| JUnit core/resource/persistence checks | Reports and test output | Headless-only; no screenshot |
| Actual loot/crafting GameTest server | Logs and available results | Headless GameTest; no rendered client or screenshot |
| Client layout demo | Real client renders of synthetic view data | Separate layout fixture; no world/server; not proof of headless behavior |
| In-game editor evidence | Actual client in a fresh generated world, displaying real server views | Separate integrated-world run; direct test bridge; not proof of remote multiplayer transport or the separate GameTest execution |

Important in-game scenarios include item search, source discovery, same-pool siblings, before/after preview, conditional/read-only sources, the applied server state and rollback. Use fixture-only registered content plus vanilla resources. Record any scenario that fails or is not reached rather than substituting a generated image or a screenshot from a different test.

Every capture retains its original pixels and is associated with its own scenario, source commit, run URL and attempt. A screenshot shows the displayed state; behavioral assertions and logs establish the checked behavior. Capture files that exist after a failed run are retained and labelled as partial evidence, never marked as passed just because the PNG exists.

## Reuse and data boundaries

Reuse existing screenshots and results from completed runs when they address the requested scenario. Keep their original source/run labels. Do not rerun a completed job solely to duplicate evidence or relabel older evidence as belonging to a newer commit. A new code change or uncovered scenario can require a new scoped run.

Never include real server/player saves, `playerdata`, credentials, environment dumps, downloaded asset directories, private pack exports or unauthorized third-party assets. Only the generated CI test content and explicitly allowlisted reports, logs, PNGs and production JAR are packaged. No screenshots are fabricated, regenerated, cropped or annotated in place.

The evidence collector refuses to run outside GitHub Actions and refuses to overwrite an existing output directory. It copies original PNGs byte-for-byte and records their SHA-256.
