# Verification status — 2026-12-02

**December 2 UI follow-up: beta.3 compact native verification passed in
[run 46946564969](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46946564969),
commit `b60a1d6a2c0b850b2ea2ed7c1475995cf7019003`.** Nine original compact
captures verify world visibility, native pool/weight navigation, guarded
Apply, backup rollback and Close. Actual server loot/crafting and the client
recipe returned after rollback; the unrelated source and inventory were
preserved. The exact candidate remains SHA-256
`c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba`.
Seven completed normal-size captures, actual edits and ordinary reload from
run 46939943914 are reused for that identical JAR, with its later fixture
mouse-release failure retained. Both original push events eventually ran;
no new run or trigger was needed when harvesting the first green result.
See [exact candidate, consolidated evidence and trigger audit](world-visible-editor.md).

**The same exact beta.3 also passed native Survival crafting in
[run 46991214012](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46991214012),
commit `94a8be97bdcc0c66df97c7ea484b500ec2a8b7c2`.** Twenty-eight native
inventory clicks and 15 matched client/server observations prove actual
ingredient consumption and output taking before recipe disable, no output or
consumption while disabled, and normal crafting after rollback. An unrelated
vanilla recipe was crafted in each state; its source and all unrelated recipe
IDs stayed unchanged. Nine new original captures and 320 checked file hashes
are in the consolidated artifact. The compact job and earlier matrices were
skipped. See [native recipe application evidence](native-crafting.md).

**The fresh unopened chest interaction gap also passed on exact beta.3 in
[run 47006972673](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47006972673),
tested commit `a697e6e6abf0d82c76f02a4217d0ce8921cc7388`.** Twelve raw NBT
witnesses and six real container-open events establish first native use of
six distinct preplaced chests. With fixed seed 42, the selected table produced
three diamonds, then three emeralds while its diamond entry was disabled,
then three diamonds in the exact baseline slots after rollback. Each fresh
unaffected control produced one diamond; prior opened contents, original
resources, loaded recipe IDs and empty player inventory stayed unchanged.
All nine original captures were inspected and all 350 bundled checksums matched.
Recipe and compact checks were reused, not repeated. The preceding fixture-only
compile failure has no screenshot. See [native chest evidence and scope](native-chests.md).

**Exact beta.3 normal restart persistence passed in
[run 47020436328](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47020436328),
tested commit `648ede48f93589c714b96646eed7dd498cf2822c`.** One native
selected-entry disable was saved, the dedicated server stopped normally,
and new server/client processes reopened the same disposable save. The rule
file bytes and loaded restriction persisted; the reopened editor showed the
disable. Both original chests remained unresolved until native first use
after restart. The selected chest yielded three emeralds/no diamonds and
the control one diamond, with all slots matching the prior accepted result.
Original resources, loaded recipe IDs and empty inventory were unchanged.
Five new originals were inspected and all 391 bundled checksums matched.
No before/disable/rollback matrix, recipe or compact case was repeated.
The second client used the documented NeoForge `earlyWindowControl=false`
workaround after a pre-gameplay early-display failure in the preceding run;
default early-window startup is outside this pass. See
[normal restart evidence, retained failure and scope](chest-restart.md).

**Exact beta.3 native nested-reference editing passed in
[run 47031865430](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47031865430),
tested commit `d664cb3e90312192f8a5ad1138e010611329b7bc`.** Twelve native
screen clicks covered search, item/source selection, scope preview and Apply.
Only the existing parent loot-table reference was disabled. With matched seed
42, native first opens changed from three diamonds to an empty fresh chest;
the independent control remained one diamond in the same slot. The loaded
child/control tables, original resources, recipe IDs, prior opened contents
and empty inventory were preserved. Eight originals were inspected and all
428 bundled checksums matched. The exact approved lower-pack bytes were reused;
restart/persistence and older passing matrices were skipped. The existing
disposable early-window-off launch setting retains its stated limitation.
See [native nested edit evidence and provenance](nested-chests.md).

**Exact beta.3 native nested-reference restoration passed in
[run 47035380719](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47035380719),
tested commit `36f4726a24be4558d6a0562a57c2deeacb54b227`.** The ordinary
operator used native search, source selection, Preview restore original and
Apply. One settled reload removed only the parent override. The next unopened
selected chest returned to all 27 prior baseline slots (three diamonds), and
the unrelated control still contained one diamond in its baseline slot.
The loaded shared child/control tables, original resources, recipe IDs and
empty inventory were unchanged. Six originals were inspected and all 464
bundled checksums matched. Only the accepted synthetic disable rule was
recreated before first launch; the baseline and disable observations were
reused unchanged. No restart/persistence, recipe, compact or prior matrix was
repeated. See [native restoration evidence and its limits](nested-restore.md).

All server-class bytes match beta.2; the following older full-JAR results
retain their original beta.2 scope and are not relabelled beta.3 passes.

Status: **beta.2 passed core, actual-server, native visual, dedicated lifecycle, public effective-stack precedence and interrupted selective-source recovery checks. Both overlapping-reload orders and abrupt prepared-restoration recovery passed. Complete live Unyielding compatibility remains unverified.**

The authorized target is `WeepingAngeIs/zLoot-and-Recipe-Manager`, on isolated branch `codex/loot-recipe-manager-20261130`. Its base commit is `5816347e9524b6d4a358ccd3b1819b4a90a39b82`.

The user explicitly authorized the prepared public source push to the named isolated branch and execution of its free standard GitHub-hosted workflow on 2026-11-30. Earlier blocked transfer attempts produced no build or test evidence. Merging, default-branch changes, releases, paid runners, visibility changes and live/TEST installation remain excluded.

## Current beta.2 regression evidence

[Run 46837443554, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46837443554), at commit `6f9f7b319f015493acbce3a9316eacfe08e4ce24`, passed 34 unit tests (no failures, errors or skips), the actual server scenario, seven separate layout captures and twenty integrated-world captures. These are fresh results for the changed production binary; none of the older beta.1 visual captures were attributed to beta.2.

Candidate: `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.2.jar`, 99,765 bytes, SHA-256 `1508f0b67ad5239c0de6ff87b58c79e77ec633171d1349730ca23df72c15b37d`. The [named regression artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46837443554/artifacts/15582308224) passed all packaged-runtime and evidence validation gates. Its 62 file checksums matched after download. Headless results have no screenshot; the 27 original native captures retain their separate layout/integrated-world scopes. The dedicated workflow reused this completed matching bundle unchanged.

## Passing interrupted selective-source recovery

[Run 46934111275, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46934111275)
passed at tested commit `2cb695a26c87964c28dae19100c18a8a69e5072b` with the
unchanged beta.2 archive above. The new native client disabled only the selected
diamond entry, reviewed restoring it, and submitted Apply. A bounded
fixture-only listener held the real prepared reload before commit. After the
original native capture, only that disposable server JVM halted abruptly with
exit code 73; no normal stop hook or timeout released the transaction.

A fresh server process recovered the byte-identical prior non-empty rule
snapshot, removed the prepared journal and wrote the actual
`rollback / startup-recovery` audit entry. A fresh client displayed the
recovered restriction, same-pool sibling, other source and unrelated recipe.
A new reviewed restoration then succeeded.

Actual selected loot stayed at 0 diamonds / 192 emeralds while disabled,
including after recovery. The unrelated source still yielded 64 diamonds.
The fixture diamond recipe and vanilla iron-nugget recipe retained their
source hashes and exact assembled outputs on server and client. The fresh
restoration returned selected loot to the original 138 diamonds / 54 emeralds.
These are 64-seed deterministic behavior comparisons, not odds estimates.
Synthetic inventories remained unchanged.

The [named consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46934111275/artifacts/15635679130)
is `loot-recipe-manager-recovery-evidence-46934111275-attempt-1`, ZIP
10,111,443 bytes, SHA-256
`e0d96d9f2aa27242379384f063e444efebe4cd4f4a9ed63b146c34b0df755dd6`.
All 227 file checksums matched after download. The hosted validator reports
`newRecoveryChecksPassed:true` and no errors. Runtime identities prove
Minecraft 1.21.1, NeoForge 21.1.249 and Java `21.0.13.1+2-LTS` against the
exact packaged production JAR.

All twelve new original PNGs were visually reviewed, including the real
waiting preview, connection loss, recovered source/pool, unaffected source
and recipe, and successful fresh restoration. Native Minecraft notices are
preserved. The bundle retains the complete previous stack/lifecycle/regression
evidence unchanged, with original run and scope labels. There are 70 beta.2
captures plus one separately labelled beta.1 diagnostic; headless results
have no screenshot. The three previous test workflows were skipped.

See [the method, exact evidence and limits](interrupted-recovery.md).
This covers one abrupt JVM interruption during a prepared transaction,
not physical power loss, disk failure, every interruption boundary or private
full-pack parity.

## Passing public effective-stack follow-up

[Run 46848893416, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46848893416)
passed the new five-state comparison at tested commit
`412349165c67ffaf3ab8196a3120b419b8591ece`. Production source and the candidate
JAR are unchanged from the green beta.2 archive above. The separate workflow
skipped both existing regression and dedicated-lifecycle jobs.

The [named consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46848893416/artifacts/15588545403)
is `loot-recipe-manager-stack-evidence-46848893416-attempt-1`. Its ZIP is
8,277,145 bytes, SHA-256
`3bf25552055d2a463b88803c67003d849936ce2b6071007340d19288e00dc6e2`.
All 178 file checksums matched after download; `newStackChecksPassed:true`
and an empty validation-error list agree with the passing job.

| Public fixture state | Actual observed result |
| --- | --- |
| Upper pack wins | Server and client assemble two emeralds; direct and nested loot each yield 42 diamonds and 150 emeralds across 64 seeded samples of three rolls. Three resolved tag members remain. |
| Ordinary unchanged-stack `/reload` | Winning sources, resource/codec/tag digest and all deterministic actual results match the first state exactly. |
| Reversed pack order | Server and client assemble one diamond. Actual direct/nested loot changes to 138 diamonds and 54 emeralds; winning pack/hash and loaded weight change accordingly. |
| Conditional top layer | The false load condition removes the recipe on both sides without falling back to a lower recipe. Direct and nested loot are empty. Tag replacement leaves gold ingot only and actual tag loot produces only gold. |
| Restored original stack | Effective digest and every deterministic actual result return exactly to the first state. |

Every transition completed exactly one native reload before the next began.
Manager rules stayed empty, the editor remained available, inventories were
unchanged and the unrelated source continued producing its original result.
The server report has 168 recorded checks; the client has 113 recorded checks
and completed steps. These counts are fixture observations, not new unit-test
counts. Samples compare behavior; they do not estimate probabilities.

All fifteen new original native captures were inspected. Each state has a
recipe, loot-entry and tag-entry capture. Source selection, condition state and
tag membership are readable; original Minecraft tutorial/chat toasts remain and
obscure part of some long hash lines. Full hashes are verified in the reports.
The client used the actual dedicated connection and manager payloads, with no
direct server bridge or injected views. The actual loot/crafting assertions
are recorded separately from the screenshots.

The complete green run 46838468944 bundle was reused byte-for-byte, including
its separately identified regression captures and older failed reproduction.
No passing beta.2 case was rerun. Previous headless results have no screenshot;
prior layout demos retain their own actual run and synthetic scope.

See [the public input/precedence method](stack-precedence.md). The fourteen
fixture input files are original and contain no private server data. Exact
current Unyielding resource bytes, enabled order and external mod behavior are
still not certified. Hosted logs include unavailable Linux narrator `flite`
and the existing flat-world-default diagnostic; narration was not tested and
neither prevented the recipe/loot/client checks.

## Passing dedicated compatibility evidence

| Field | Verified value |
| --- | --- |
| Dedicated run | [46838468944, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46838468944) |
| Tested source commit | `227747bd619d34ff5c3b800259d6daa61820bac8` |
| Production candidate | The exact beta.2 JAR and SHA-256 above, loaded from its archive |
| Runtime target | Minecraft 1.21.1, NeoForge 21.1.249, Java 21 (hosted Temurin 21.0.13.1+2-LTS) |
| Consolidated artifact | [loot-recipe-manager-dedicated-evidence-46838468944-attempt-1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46838468944/artifacts/15584140788) |
| Artifact ZIP SHA-256 | `60709ed33a236b3442288befa9b29b586df6f4f2bee96d6194c609b3f17852de` |

The run and all configured steps passed. The artifact reports `newDedicatedChecksPassed:true` and no validation errors. All 125 file checksums matched after download. The candidate contains no fixture classes/resources, worlds or player files. Only original public fixture inputs were used; no private current server data was read or included.

| Requested check | Observed result |
| --- | --- |
| Dedicated editor and normal reconnect | Native search, same-pool navigation, source disable and recipe disable used actual client/server payloads over loopback TCP. A normal disconnect and new connection preserved restrictions and synchronized recipes. No direct server bridge or injected view was used in these dedicated scenes. |
| Permissions | Actual permission revocation rejected the request with the level-2 requirement while retaining the ordinary connection. Synthetic inventory hashes remained unchanged. |
| External reload first | The edit was rejected before persistence changed. Only one native reload body ran; selected weight stayed 0, the recipe stayed disabled, unrelated loot remained available, and editing unlocked afterward. |
| Manager edit first | The edit completed with selected weight 2; the concurrent external reload was rejected with a retry message. Only one native reload body ran. Saved rules, loaded loot, crafting and the settled client view agreed. |
| Full process restart | The first dedicated server stopped normally. A different server JVM loaded byte-identical persisted overrides; a fresh addon client JVM received the restricted source and recipe state. |
| Optional client | A separate NeoForge client without the manager JAR connected successfully. Both archive/class absence and the missing optional channel were verified. Server rules stayed active; the admin command displayed the optional-client guidance. |
| Rollback after restart | A real client preview/apply restored the original backup. Actual crafting, loot, client recipe state and editor availability were restored without a pending journal. |

Neither controlled reload hold timed out. Actual loot checks used 128 documented deterministic seeds and three rolls: source disable yielded 0 selected diamonds; the weight-2 case yielded 254 diamonds and 130 emeralds; rollback restored the original 281/103 baseline. The unrelated source still yielded its diamond. These are behavioral comparisons, not probability estimates. Both concurrency reports verified the loaded entry, actual loot, crafting, saved rule count and absence of a pending transaction or editor lock.

The artifact contains 16 new original dedicated PNGs plus the unchanged regression bundle's 20 integrated-world and seven synthetic-layout PNGs: **43 beta.2 captures**. One separately labelled beta.1 failure PNG is retained under `before-fix/` and is not beta.2 passing evidence. Each original keeps its actual scenario, run, commit, process and archive identity. Representative dedicated captures include `05-normal-reconnect-entry.png`, `09-manager-reload-settled.png`, `10-process-restart-entry.png`, `13-process-rollback-restored.png` and `15-no-addon-admin-message.png`. Key reconnect/reload/restart/rollback/no-addon originals were visually reviewed; native Minecraft toasts are preserved.

The matching regression bundle separately records 34 passing unit tests and the real-server GameTest's 149 assertions across all eight stages, including the original modded fixture case. These headless checks have logs/results and **no screenshot**. The seven layout images are a separate synthetic visual demo; integrated-world scenes retain their declared bridge/payload scope. The complete green regression job was not rerun for the dedicated fixture or this documentation update.

## Dedicated follow-up and correction

The first dedicated run, [46835339044](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46835339044), verified native edits, actual loot/crafting, normal TCP reconnect and permission denial, then exposed a fixture deadlock. Vanilla reload waits inside a server tick while pumping tasks; the original tick-only control reader could not acknowledge its own held reload. The revised fixture posts server-thread observation tasks independently and bounds its artificial hold to 25 seconds. The original captures remain diagnostic evidence with their own run identity.

The revised run, [46836135730](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46836135730), reproduced an actual inconsistent result in the unchanged beta.1 JAR. After two overlapping resource reloads and the fixture's timed release, the manager reported success and saved relative weight 1, while the actual selected loot entry remained weight 0. The report records `consistent:false`, `fixtureGateTimedOut:true`, and two native reload invocations. The NeoForge data-map reload also reported a null prepared result. The exact reproduction is retained in [its named original evidence artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46836135730/artifacts/15581229366). No full dedicated compatibility pass is claimed for either run.

The verified beta.2 correction admits one resource generation per server. An edit is rejected before persistence changes if an external reload is active; external reloads are rejected while an edit is applying, verifying, committing or rolling back. Rejection requires an explicit retry after completion, so no delayed reload is silently queued. A one-call manager marker is consumed before native task pumping, preventing a nested external call from inheriting that permission. Cancellation of an observer's future does not unlock an unfinished native reload. The target's already-present MixinExtras 0.5.3 supplies the method wrapper; no extra runtime JAR is added.

Because production bytes changed, old beta.1 results cannot certify beta.2. Fresh core, real server and native visual checks passed in run 46837443554 before the dedicated fixture accepted that matching green bundle and passed in run 46838468944.

## Previous beta.1 tested build and evidence

| Field | Verified value |
| --- | --- |
| Passing build/server run | [46576871027, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46576871027) |
| Tested source commit | `2b04d95e03910bb81a7e2654f93bd7a604db4349` |
| Production JAR | `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.1.jar` |
| JAR size | 95,155 bytes |
| JAR SHA-256 | `417692007ccf2f088417ecfd4bc15b813b191ebef079a6047487ab245c30e168` |
| Runtime target | Minecraft 1.21.1, NeoForge 21.1.249, Java 21 |
| Consolidated artifact | [loot-recipe-manager-evidence-46576871027-attempt-1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46576871027/artifacts/15453900058) |
| Artifact ZIP SHA-256 | `8eeb28fc4c01f7ee685637caca7089635237f067ba20d1c0bbd18181c016b00e` |

The production JAR was loaded as an archive, alongside a separate test fixture archive. Runtime identity, class origins and class-resource bytes matched the delivered production archive. Archive inspection found no test fixture classes, fixture resources, saved worlds or player files in the production JAR. All 60 checksums in the evidence bundle matched the downloaded files, and all 27 reused PNGs were byte-identical to their original captures. These inspections did not execute project code locally.

| Scope | Result | Screenshot status |
| --- | --- | --- |
| Core/resource/persistence unit tests | 29 passed; 0 failures, errors or skips | Headless only; no screenshot |
| Actual loot, crafting and permission GameTest | One required scenario passed; 149 assertions; all eight ordered stages complete | Headless server; no screenshot |
| Separate client layout demo | Seven accepted original scenarios, including 320x240 and 640x360 GUI sizes | Reused original PNGs from run 46573631776 |
| Separate integrated-world editor/lifecycle checks | Twenty accepted original scenarios, including actual payloads, disconnect/rejoin and rollback | Reused original PNGs from run 46573631776 |

The eight completed headless stages cover baseline discovery and actual generation/crafting; invalid-batch atomicity; previews and permission denial; selected-source and recipe disable; normal reload and a fresh actor view; first rollback; relative weight 3 to 1; and second rollback, unchanged inventories and permission revocation. Search includes registry IDs and a spaced display name through the returned next-page request. The modded case uses a disposable registered relic, two independent sources, same-pool diamond, nested tables, an optional merged tag, false conditions, a dynamic read-only source and a scoped existing global loot modifier. The deterministic 128-seed sample compares behavior and is not a probability estimate.

The accepted visual originals were executed at commit `53a6c31c2805424083a4dc92f6d161c73900b84d` in [run 46573631776](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46573631776), attempt 1. That run's independent headless failure is preserved in the history below. Its successful visual stages tested the exact same production JAR bytes. The final bundle keeps their original run, commit, fixture and scenario scope under `reused-visual/46573631776-attempt-1/`; the latest visual workflow steps correctly show `skipped`, with effective outcome `reused`. The bundle's `allRequiredChecksSatisfied`, `packagedRuntimeVerified` and `allEvidenceChecksSuccessful` are true. `allConfiguredStepsSuccessful` is false because it describes raw step outcomes, including those two intentional skips.

The in-game lifecycle result records three actual request/response payload pairs and one command/response pair. It observes a full disconnect, stopped original integrated server, a new server/connection/player, the same generated world and owner, preserved rules/inventory, selected-source removal with an unaffected alternative source, and client recipe synchronization after reconnect and rollback. Original non-packet scenes use the labelled direct server test bridge. This is a same-client-process integrated-world check, not a remote multiplayer handshake or a fresh client-process restart.

## Remaining coverage and feature boundaries

- The supplied Unyielding 1.0.15 snapshot matches the target versions, but live enabled pack order, exact live config/datapack bytes and complete installed mod hashes remain uncaptured. No live or TEST installation occurred, and no historical restriction was imported.
- The complete Unyielding mod set has not been executed with this JAR. The modded runtime case is the explicitly identified fixture mod.
- Dedicated reconnect, the optional manager channel, complete server/client process restart and both overlapping external reload orders passed on loopback TCP with fixed offline synthetic profiles. Abrupt prepared-restoration recovery also passed in separate real server/client processes, preserving a prior selective disable. Internet latency, online authentication, proxies, clients without NeoForge, physical power loss, disk failure and other interruption boundaries were not tested.
- Granular edits apply to supported direct entries. Tag edits affect the whole tag entry, and nested-reference edits affect the whole reference; per-member exclusions and safely cloned caller-specific paths are not implemented. Shared-child scope is shown before applying.
- Rules are installation-scoped. Integrated worlds in one client installation share the manager configuration.
- A nonblocking rollback copy issue remains: recipe overrides share a generic summary that includes `weight 0`. Recipes have no weight control; the actual operation is recipe disable/restore.

## Hosted iteration record

The prepared tree was pushed to the isolated branch at `057a0d5e49668946f67e0d65d3608193f65a8ce4`. [The first hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46569335320) failed compilation because the loot-codec registry provider did not match the 1.21.1 API. It did not run Minecraft or capture screenshots. The next source revision repairs that API use and adds packaged-JAR runtime identity checks to every Minecraft stage. No passing test JAR is claimed at this checkpoint.

[The second hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46570991695), at `d6cb212b653048d028407ea70016852e553d3081`, compiled production code but exposed missing Minecraft-provided JSON dependencies in the JUnit source set. Its runtime stages were skipped and it captured no screenshots. The test source set now receives the target's modding dependencies, and the compile stage checks both fixture source sets before running the unit suite.

[The third hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46571281774), at `45e1916054388ef0f3c99392cfabc61d557e2fc1`, compiled all source sets and passed all 29 unit tests. All three Minecraft launches proved the packaged JAR identity. Seven original synthetic-layout PNGs were collected, but subsequent visual review found that a second background pass obscured custom text. Those captures remain original diagnostic evidence and are explicitly blocked from reuse as accepted visual evidence. The production screen's render order is corrected, and new PNG contrast assertions supplement geometry checks.

The same run's headless fixture exposed correlated adjacent random seeds in a single-roll tag sample and an unpaced 2400-tick timeout in about one second. The revised fixture checks actual tag membership, uses documented deterministic mixed seeds, preserves all behavioral assertions and applies test-only 20 TPS pacing during the scenario. Its in-game stage stalled before opening a world at the standard first-run accessibility screen; the revised driver uses that screen's native Continue path and a bounded diagnostic startup timeout. No fully passing runtime result is claimed from the third run.

[The fourth hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46573631776), at `53a6c31c2805424083a4dc92f6d161c73900b84d`, passed all 29 unit tests, all seven separate layout scenarios and all 20 actual in-game capture scenarios. Every original PNG was inspected and accepted for its stated visual scope. The in-game result includes three actual request/response payload pairs, a real open command, graceful disconnect/rejoin with a new integrated server, preserved source/recipe restrictions and inventory, and client recipe synchronization after rollback. These are separate visual/lifecycle checks, not screenshots of the headless test. The original captures, reports and JAR are in [the named evidence artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46573631776/artifacts/15451698415).

That run's headless scenario passed 20 assertions, including actual modded-item generation, optional resolved tags, nested tables, a scoped existing global modifier and crafting. It then exposed a fixture authorization error: `GameTestServer.getOperatorUserPermissionLevel()` returns 0, so `PlayerList.op(profile)` did not produce the intended level-2 administrator. The corrected fixture inserts an explicit level-2 operator entry and verifies both that exact level and the ordinary actor's level 0. Production permission checks are unchanged.

[The fifth hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46575046455), at `95aa7e6f1184214bf672b57becfb96831a4f653b`, passed the same unit and visual stages but its bounded headless watchdog stopped during world preparation. Its original thread dump identifies fixture pacing inside `MinecraftServer.prepareLevels()`. Pacing now activates only when the actual GameTest scenario begins; startup and shutdown retain vanilla task draining. The whole-run watchdog remains in place. The production JAR in both runs is byte-identical: 95,155 bytes, SHA-256 `417692007ccf2f088417ecfd4bc15b813b191ebef079a6047487ab245c30e168`.

Accepted visual evidence may be reused only after the hosted validator confirms the exact production JAR, original runtime identity, scenario completeness and original PNG hashes. Reused captures retain their original commit, run, attempt, fixture and scope. A successful visual stage from an overall failed run is not presented as a headless pass.

[The sixth hosted run](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46576278449), at `8da5cdb65440b9316289829265767a7a166753de`, verified the corrected administrator and normal startup, then exposed a first-page assumption in the display-name fixture: Stone Bricks has 11 search matches, and the exact item is on page two. The test now follows the actual returned pagination action and bounds engine-facing failure text while preserving full diagnostics in JSON. Both visual reuse paths and the collector passed independently in that run. The seventh run is the complete passing result recorded above.

## Implementation and pre-run source review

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
