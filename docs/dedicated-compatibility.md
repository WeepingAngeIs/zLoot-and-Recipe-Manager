# Dedicated compatibility fixture

This fixture extends the existing green beta evidence using separate dedicated
server and rendered client JVMs on standard free GitHub-hosted Linux Actions.
It targets Minecraft 1.21.1, NeoForge 21.1.249 and Java 21. It is not an
Unyielding installation and contains no private current server data.

The production mod was unchanged by the initial fixture addition. The dedicated
workflow accepts previous regression evidence only when the packaged production
JAR has the same SHA-256 and size as the successful regression candidate. The
previous bundle and its original screenshots retain their own run, commit and
scope. The dedicated workflow does not rerun those completed checks.

Follow-up run 46836135730 exposed conflicting saved and loaded loot after two
overlapping reloads. The beta.2 correction rejects an overlapping operation
before it can alter another generation. Its fresh matching regression evidence
is pinned to successful run 46837443554; the old beta.1 bundle is not proof of
the changed binary. A labelled subset of the original failing run is retained
under `before-fix/` for comparison. See `verification-status.md` for the reproduction.

## New checks

- Connect a packaged addon client to a separate packaged dedicated server over
  loopback TCP. Search through the native screen and use actual preview/apply
  mouse callbacks. Verify selected-source removal, unaffected unrelated loot,
  actual crafting and client recipe synchronization.
- Disconnect normally and reconnect to the same server with a new connection.
  Recheck rules, recipes, permissions and unchanged synthetic inventory hashes.
- Exercise both concurrent orders: external `/reload` before a client edit,
  and external `/reload` while an edit is pending. A test-only delayed reload
  listener creates a controlled overlap. After both futures finish, require
  saved rules, actual loaded loot, crafting and editor availability to agree.
  A clean edit rejection is allowed only if both saved and active rules remain
  unchanged. The fixture never changes production rules directly.
  Fixture signals enqueue server-thread tasks independently of the tick callback,
  because vanilla reload can wait inside a tick while pumping server tasks. A
  25-second independent release bounds the artificial hold and fails that case.
- Stop the server normally, start a new JVM against the same disposable fixture
  directory, and verify that persisted rules still govern actual behavior.
- Connect a separate NeoForge client whose classpath omits the manager JAR.
  Verify the optional channel is absent, the server restrictions still apply,
  and the actual admin command explains how to obtain the optional client UI.
- Connect a fresh addon client JVM and apply an actual reviewed rollback to the
  original backup. Verify restored crafting, loot and client recipe state.

The fixture uses only an original public recipe and two loot tables containing
vanilla items. It never grants items or edits inventories. Fixed synthetic
profiles are used solely inside the disposable runner; evidence includes only
inventory hashes, not player files or world saves.

## Execution and evidence

The `Dedicated compatibility and lifecycle` workflow runs on the exact authorized
branch for a commit with `[compat-only]` in its message. That marker skips the
older regression workflow, preventing duplicate completed tests. A production
change must first obtain new matching regression evidence; the dedicated runner
rejects a different JAR rather than attributing old results to it.

One named `loot-recipe-manager-dedicated-evidence-RUN-attempt-ATTEMPT` artifact
contains the candidate, current results/logs, native original captures, checksums
and the byte-preserved previous green bundle. Every new PNG has a scenario,
source commit, Actions run, process identity and archive identity in its report.
Headless results have no screenshot. A failed or incomplete scenario is retained
as partial diagnostic evidence and is not reported as a pass.

[Run 46838468944, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46838468944)
passed every new dedicated check at commit
`227747bd619d34ff5c3b800259d6daa61820bac8`. Its
[named consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46838468944/artifacts/15584140788)
contains 16 new dedicated originals and the unchanged matching regression bundle.
Neither artificial reload hold timed out. Consult `verification-status.md` and
the artifact's manifest/reports for exact identities and outcomes. This loopback
fixture does not prove a complete live Unyielding mod set, online authentication,
internet latency, proxy compatibility or clients without NeoForge.
