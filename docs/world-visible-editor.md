# World-visible editor follow-up

## Current checkpoint — December 2

**The beta.3 compact native continuation passed. Its exact packaged JAR also
has the reused, completed normal-size native and ordinary-reload evidence.**

Exact candidate: `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar`,
100,002 bytes, SHA-256
`c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba`.

[Run 46946564969, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46946564969)
passed at tested commit `b60a1d6a2c0b850b2ea2ed7c1475995cf7019003`.
The [consolidated evidence artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46946564969/artifacts/15642932323)
is `loot-recipe-manager-panel-evidence-46946564969-attempt-1`, ZIP
14,346,159 bytes, SHA-256
`3ab8537f1b0edbcf4f2ce85a3dda776dc49f333d2876778936a90edc314ffe6b`.
All 290 listed file checksums were verified after download. The manifest
reports `newPanelChecksPassed: true` and no validation errors. All nine new
compact originals were visually inspected; the seven accepted normal
originals retain their previous inspection and original provenance.

The compact run used separate dedicated-server/client JVMs on Minecraft
1.21.1, NeoForge 21.1.249 and Java `21.0.13.1+2-LTS`. Both runtime identity
reports confirm the exact production JAR above and class/archive byte matches.
There was no local build or Minecraft launch during evidence harvest.

### Trigger audit of the saved checkpoint

The saved `f7eb34ac216277cdd58fc46025499405d2b630d5` documentation checkpoint
correctly recorded that no Actions run had appeared at that earlier check.
The subsequent GitHub check suites and workflow events show that the original
push events created successful runs later. Both were complete before this
continuation inspected them; no branch Actions job was active.

| Source commit | Existing run | Event | Run created / completed, December 2 (UTC−06:00) | Result |
| --- | --- | --- | --- | --- |
| `b60a1d6a2c0b850b2ea2ed7c1475995cf7019003` | [46946564969](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46946564969) | `push` | 13:02:20 / 13:05:25 | Success; first suitable result harvested |
| `96f92b7de04444482b79fab3760524a48d7ef7cc` | [46946862570](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46946862570) | `push` | 13:03:48 / 13:08:39 | Success; same source tree, not rerun or needed for the accepted evidence |

Both commits have reviewed tree `f66f55cb4aa709bf7d321d8bca33bb302862bd13`.
Their GitHub Actions suites are respectively `126975547058` and
`126976323457`; the other four workflows on each commit skipped their tests.
An unrelated app's earlier queued, empty check suite was not an Actions job.
The evidence establishes delayed run creation, but does not establish why
GitHub delayed it. The original launch blocker is therefore closed. No new
dispatch, trigger push, rerun, credential change or repository-setting change
was needed. This evidence update changes documentation only with `[skip ci]`.

### Accepted compact result

At native 640×480 / GUI 320×240, the 256×192 panel leaves **36%** of the
world outside its backing. All seven compact editor frames passed bounds,
text/control separation and clipped-Apply checks. Each frame's 2,784 sampled
world-margin pixels matched the native baseline exactly (mean RGB difference
0); the textured region contained 355 distinct colors and brightness range
189. Measured heading/footer contrast was 14.74 / 9.10. The visible world,
text, controls and final return to the world were also checked in the original
PNGs. The proof concerns this fixture and these two window/GUI sizes.

The client recorded 13 accepted native mouse hits, native row/input clicks,
typed weight input and wheel scrolling. The compact weight preview did not
apply a second weight change. A clipped Apply stayed inactive, fresh async
preview focus did not inherit the input focus, and Enter or an outside-body
click could not apply it. Scrolling made the full reviewed action reachable.
Native backup selection and Apply restored the original complete rule snapshot.

| Actual dedicated-server state | Selected entry weight | Selected diamond / emerald results | Recipe loaded / crafting matches | Unrelated source diamonds |
| --- | --- | --- | --- | --- |
| Original fixture | 3 | 281 / 103 | Yes / yes | 1 |
| Selected source and recipe disabled for rollback setup | 0 | 0 / 384 | No / no | 1 |
| After native compact backup rollback | 3 | 281 / 103 | Yes / yes | 1 |

These are 128 deterministic mixed-seed samples with three selected-pool rolls
each, comparing actual loaded behavior; they are not probability estimates.
The client recipe also returned. Synthetic inventory hashes stayed unchanged,
the saved and loaded rules agreed, and no lock or pending journal remained.
Native Close returned to the world, followed by graceful client departure and
the ordinary server-stopped event. This compact run does not repeat process
restart or reconnect coverage.

### Reused normal result

The completed normal-size stages were tested at commit
`6643d584dbfd1e2efbfa661219d387d5b77207d5` in run `46939943914`.
Their 456×300 panel on the 640×360 GUI leaves 40.625% of the world outside its
backing. Every sampled outside-world pixel remained identical in all six
editor frames. Actual selected loot across 128 deterministic seeds / 384 rolls
changed from 281 diamonds + 103 emeralds at weight 3 to 254 + 130 at weight 2,
then 0 + 384 after selective disabling. The unrelated source still produced
one diamond. The recipe restriction and persisted rule bytes survived ordinary
reload. These samples compare actual behavior; they are not odds estimates.

## Audit and change

The December 2 request requires the editor to keep the game world visible.
The prior beta.2 screen used a `0xEE0B1020` full-screen fill and a second
large body backing. Its original recovery captures show the resulting
obstruction, so they cannot establish compliance with the new requirement.

The beta.3 candidate changes only the client `ManagerScreen` and version
metadata. A centered panel leaves clear margins on every side. The panel,
header, footer and source rows have local translucent backing. No full-screen
fill, dim or blur is requested. Text, input coordinates, scrolling, scissoring,
mouse bounds and Close all use panel-relative geometry. Async focus reset,
disabled controls and the prohibition on activating a clipped Apply remain.
The screen remains non-pausing.

Server recipes, loot transforms, source fingerprints, permissions, network
protocol, reload gate, backups, startup recovery and transaction code are
unchanged. The hosted gate compares every packaged entry against the previous
green beta.2 JAR and permits differences only in `ManagerScreen` classes
and the two version metadata entries. It records every unchanged server-class
hash and rejects any other difference.

## Native verification method

The exact packaged candidate runs on Minecraft 1.21.1, NeoForge 21.1.249 and
Java 21 in the same approved disposable dedicated fixture. The free standard
GitHub-hosted workflow `World-visible native editor` runs only for
`[panel-only]` commits or an authorized dispatch. Other passing matrices
skip this marker.

The client uses its actual TCP connection, operator command, server views,
mouse callbacks, character/key input, wheel scrolling and native window resize.
No client view is injected and no direct integrated-server bridge is used.
The fixture builds a small original vanilla-block courtyard, fixes daylight
and camera position, disables clouds/tutorial prompts and clears vanilla
toasts before the comparisons. No external assets, real player files or
current/private server data are used.

The first hosted attempt ([46937880817](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46937880817),
commit `8b65b5066e1019c8ae9dfcc0bf1d479ebb5e06ae`) built the candidate and
passed the archive-preservation gate, then stopped at the first screenshot
comparison. Every sampled channel difference was nonnegative: the outside
world became slightly brighter (mean difference 3.1767 RGB levels), consistent
with initial native brightness/vignette settling. Its original frames are
diagnostic evidence, not a passing visual sequence. The follow-up allows
30 seconds of ordinary rendering before the first baseline, instead of three.
It keeps normal graphics, the live world, the exact candidate and both pixel
thresholds unchanged; it does not freeze rendering or edit captures.

Sixteen original native PNG scenarios cover:

- Normal 1280×720 window / 640×360 GUI: world baseline, native search, same-pool
  navigation, weight preview, selected-source disable, recipe disable and the
  settled view after an ordinary operator `/reload`.
- Compact 640×480 window / 320×240 GUI: new world baseline, scrolled pool,
  weight input, long preview at top/bottom, native backup selection and
  rollback review/apply, restored source and Close returning to the world.

For each editor frame, the probe checks at least 35% of the world area lies
outside the panel, visible controls and wrapped text do not overlap, and
clipped actions are inactive. Original PNGs are read without modification for
header/footer contrast and a textured world-margin comparison against the
same-size baseline. That comparison requires at least 97% of sampled pixels
to agree within three RGB levels, with mean channel error no greater than two.
The accepted originals have also been visually inspected.

The exact JAR's actual loaded loot, crafting, saved rules and client recipe
state agreed after native weight/source/recipe edits, ordinary reload and
native backup rollback across the two explicitly scoped runs. Synthetic
inventories stayed unchanged.

### Completed normal stages and compact continuation

[Run 46939943914](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46939943914),
commit `6643d584dbfd1e2efbfa661219d387d5b77207d5`, completed the seven
normal-size captures and actual native weight, selective-disable, recipe and
ordinary-reload stages. Every sampled world-margin pixel was identical to
the settled world baseline in all six editor captures; no tolerance change
was needed. The candidate remained SHA-256
`c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba`.

The parent run then failed in the fixture helper: the native Close click
successfully removed the screen, but the helper tried to call mouse release
on the now-null screen. This is retained as a failed run, not relabelled green.
The helper now sends release only if the clicked screen still exists.
Production code and the JAR are unchanged by this fixture correction.

The continuation reuses only those completed normal stages. It pins their
original manifest, verifies every recorded file and exact runtime/JAR identity,
requires the precise later Close-helper failure, and validates all seven
completed capture proofs plus the actual weight/reload results. The entire
original bundle is copied unchanged, including its failure diagnostic and
nested earlier beta.2 evidence.

Only compact verification continued in a fresh disposable fixture. Real native
controls prepared a selected-source and recipe restriction with an original
empty backup; this setup was necessary for the new compact rollback. The
normal visual sequence, weight-change test and ordinary-reload test are not
repeated. The nine compact PNGs retain the new run/commit, and the seven reused
normal PNGs keep run 46939943914 and its tested commit. No fresh-process or
same-session continuation of that previous disposable world is claimed.

## Evidence and limits

The named artifact `loot-recipe-manager-panel-evidence-46946564969-attempt-1` holds
the new exact JAR, original captures, reports/logs, original fixture inputs and
the complete normal-stage bundle, including its earlier recovery bundle,
copied unchanged. Previous beta.2
results keep their original run, commit and JAR identity. They are not claimed
as full-archive beta.3 passes or evidence of the new layout. The class-byte
comparison is separately labelled; headless prior checks have no screenshot.

Original compact captures are under `screenshots/panel/`:

| Original PNG | Scenario |
| --- | --- |
| `07-compact-world.png` | Native 640×480 world baseline |
| `08-compact-pool.png` | Scrolled same-pool siblings, selected source disabled |
| `09-compact-weight-entry.png` | Native source row and weight field |
| `10-compact-weight-preview-top.png` | Long review; clipped Apply cannot activate |
| `11-compact-weight-preview-bottom.png` | Native scroll reaches complete Apply and warnings |
| `12-compact-rollback-preview.png` | Original backup selected through its native row |
| `13-compact-rollback-bottom.png` | Complete reviewed rollback action and progression warning |
| `14-compact-restored.png` | Server-confirmed original source, weight 3 |
| `15-compact-closed.png` | Native Close returns to the world |

The seven accepted normal captures remain under
`reused-normal/46939943914-attempt-1/screenshots/panel/`, named
`00-normal-world.png` through `06-normal-reloaded.png`. Their original run
and commit are preserved. That bundle's later failure diagnostic remains
diagnostic evidence; it is not counted among the 16 accepted UI scenarios.
The new run's `results/panel/` contains client/server states, native proofs,
packaged runtime identities, archive comparison and orchestration results.

No full-pack, internet/proxy, other-resolution or physical power-loss coverage
is implied. No other mod, TEST/live installation, PC, default branch or release
is changed. Normal-size results above are complete stages of a later-failed
fixture run; the compact continuation is a successful separate run using the
identical production JAR. All 23 server-class entries and every other
non-UI packaged entry, except version metadata, match the verified beta.2 JAR.
