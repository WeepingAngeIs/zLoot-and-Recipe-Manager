# Verification status — 2026-11-30

Status: **authorized hosted verification in progress**.

The authorized target is `WeepingAngeIs/zLoot-and-Recipe-Manager`, on isolated branch `codex/loot-recipe-manager-20261130`. Its base commit is `5816347e9524b6d4a358ccd3b1819b4a90a39b82`.

The user explicitly authorized the prepared public source push to the named isolated branch and execution of its free standard GitHub-hosted workflow on 2026-11-30. Earlier blocked transfer attempts produced no build or test evidence. Merging, default-branch changes, releases, paid runners, visibility changes and live/TEST installation remain excluded.

The prepared tree was pushed to the isolated branch at `057a0d5e49668946f67e0d65d3608193f65a8ce4`. [The first hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46569335320) failed compilation because the loot-codec registry provider did not match the 1.21.1 API. It did not run Minecraft or capture screenshots. The next source revision repairs that API use and adds packaged-JAR runtime identity checks to every Minecraft stage. No passing test JAR is claimed at this checkpoint.

[The second hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46570991695), at `d6cb212b653048d028407ea70016852e553d3081`, compiled production code but exposed missing Minecraft-provided JSON dependencies in the JUnit source set. Its runtime stages were skipped and it captured no screenshots. The test source set now receives the target's modding dependencies, and the compile stage checks both fixture source sets before running the unit suite.

[The third hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46571281774), at `45e1916054388ef0f3c99392cfabc61d557e2fc1`, compiled all source sets and passed all 29 unit tests. All three Minecraft launches proved the packaged JAR identity. Seven original synthetic-layout PNGs were collected, but subsequent visual review found that a second background pass obscured custom text. Those captures remain original diagnostic evidence and are explicitly blocked from reuse as accepted visual evidence. The production screen's render order is corrected, and new PNG contrast assertions supplement geometry checks.

The same run's headless fixture exposed correlated adjacent random seeds in a single-roll tag sample and an unpaced 2400-tick timeout in about one second. The revised fixture checks actual tag membership, uses documented deterministic mixed seeds, preserves all behavioral assertions and applies test-only 20 TPS pacing during the scenario. Its in-game stage stalled before opening a world at the standard first-run accessibility screen; the revised driver uses that screen's native Continue path and a bounded diagnostic startup timeout. No fully passing runtime result is claimed from the third run.

[The fourth hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46573631776), at `53a6c31c2805424083a4dc92f6d161c73900b84d`, passed all 29 unit tests, all seven separate layout scenarios and all 20 actual in-game capture scenarios. Every original PNG was inspected and accepted for its stated visual scope. The in-game result includes three actual request/response payload pairs, a real open command, graceful disconnect/rejoin with a new integrated server, preserved source/recipe restrictions and inventory, and client recipe synchronization after rollback. These are separate visual/lifecycle checks, not screenshots of the headless test. The original captures, reports and JAR are in [the named evidence artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46573631776/artifacts/15451698415).

That run's headless scenario passed 20 assertions, including actual modded-item generation, optional resolved tags, nested tables, a scoped existing global modifier and crafting. It then exposed a fixture authorization error: `GameTestServer.getOperatorUserPermissionLevel()` returns 0, so `PlayerList.op(profile)` did not produce the intended level-2 administrator. The corrected fixture inserts an explicit level-2 operator entry and verifies both that exact level and the ordinary actor's level 0. Production permission checks are unchanged.

[The fifth hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46575046455), at `95aa7e6f1184214bf672b57becfb96831a4f653b`, passed the same unit and visual stages but its bounded headless watchdog stopped during world preparation. Its original thread dump identifies fixture pacing inside `MinecraftServer.prepareLevels()`. Pacing now activates only when the actual GameTest scenario begins; startup and shutdown retain vanilla task draining. The whole-run watchdog remains in place. The production JAR in both runs is byte-identical: 95,155 bytes, SHA-256 `417692007ccf2f088417ecfd4bc15b813b191ebef079a6047487ab245c30e168`.

Accepted visual evidence may be reused only after the hosted validator confirms the exact production JAR, original runtime identity, scenario completeness and original PNG hashes. Reused captures retain their original commit, run, attempt, fixture and scope. A successful visual stage from an overall failed run is not presented as a headless pass.

## Work completed without executing project code

- Implemented the server-authorized source catalog, preview/editor protocol and scaled client screen.
- Implemented exact-target recipe/loot transformations and source-hash guards.
- Implemented persistence journaling, atomic writes, backup/restore, export and audit logging.
- Added checks against actual loaded recipes/loot following reload, including restoration source-drift checks.
- Prepared unit, actual-server GameTest and client-rendering fixtures.
- Added the requested consolidated screenshot evidence pipeline, including original PNG hashes, per-scenario commit/run/scope linkage, explicit no-screenshot labels for headless checks, and a separate disposable-world capture driver for real server views. The first run did not reach runtime execution.
- Performed independent source reviews of integration, UI and transaction boundaries; incorporated identified fixes.
- Inspected supplied Unyielding archives and recorded source hashes and unresolved live provenance.

Static inspection cannot establish compilation, Mixin injection success, runtime behavior or compatibility. No test result should be inferred from the existence of the test source files.

## Authorized hosted execution

1. Push only the named branch; preserve `main`.
2. Run the prepared workflow on free standard GitHub-hosted Linux.
3. Resolve compilation/runtime failures through new commits on that branch, with all builds/tests remaining hosted.
4. Inspect reports, real loot/crafting results, rendered screenshots, JAR contents and exact SHA-256.
5. Return the exact tested JAR, source commit and Actions run link with explicit remaining coverage gaps.
