# World-visible editor follow-up

## Current checkpoint — December 2

**The beta.3 UI fix is packaged and its normal-size native stages passed.
Compact native verification is prepared but blocked at workflow launch.**

Exact candidate: `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar`,
100,002 bytes, SHA-256
`c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba`.
The [existing evidence artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46939943914/artifacts/15640116800)
is `loot-recipe-manager-panel-evidence-46939943914-attempt-1`, ZIP
12,849,100 bytes, SHA-256
`f6a9bd311635abe1268f7d1d1a367f9255bad33cc706231381e7fb85a2fec0ed`.
All 258 listed file checksums were verified after download. The seven completed
normal originals were visually inspected. The eighth new frame is explicitly
the later Close-helper failure diagnostic, not a passing compact result.

The completed normal-size stages were tested at commit
`6643d584dbfd1e2efbfa661219d387d5b77207d5` in run `46939943914`.
Their 456×300 panel on the 640×360 GUI leaves 40.625% of the world outside its
backing. Every sampled outside-world pixel remained identical in all six
editor frames. Actual selected loot across 128 deterministic seeds / 384 rolls
changed from 281 diamonds + 103 emeralds at weight 3 to 254 + 130 at weight 2,
then 0 + 384 after selective disabling. The unrelated source still produced
one diamond. The recipe restriction and persisted rule bytes survived ordinary
reload. These samples compare actual behavior; they are not odds estimates.

Compact continuation source is commit
`b60a1d6a2c0b850b2ea2ed7c1475995cf7019003`. Trigger checkpoint
`96f92b7de04444482b79fab3760524a48d7ef7cc` has the identical reviewed tree
`f66f55cb4aa709bf7d321d8bca33bb302862bd13`. Both pushes reached the authorized
branch, but no GitHub Actions run was returned for either commit at this
checkpoint. The live workflow page still showed only the two prior runs.
An unrelated app's queued check was not treated as an Actions job.

The ordinary Git push fallback had no command-line credentials. The cloud
browser was signed out, and the connected GitHub operations did not expose a
new-run dispatch. No credentials were obtained, repository settings changed,
default branch modified or old job rerun. This is a launch/access blocker,
not an approval-review rejection. The next prerequisite is an authenticated
launch path for this existing workflow on the approved isolated branch.
No compact screenshot, compact rollback pass or green combined run is claimed.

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

## Prepared native verification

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
The original captures still require visual inspection.

The new JAR's actual loaded loot, crafting, saved rules and client recipe
state must agree after native weight/source/recipe edits, ordinary reload and
native backup rollback. Synthetic inventories must stay unchanged.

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

Only compact verification continues in a fresh disposable fixture. Real native
controls prepare a selected-source and recipe restriction with an original
empty backup; this setup is necessary for the new compact rollback. The
normal visual sequence, weight-change test and ordinary-reload test are not
repeated. The nine compact PNGs retain the new run/commit, and the seven reused
normal PNGs keep run 46939943914 and its tested commit. No fresh-process or
same-session continuation of that previous disposable world is claimed.

## Evidence and limits

One artifact `loot-recipe-manager-panel-evidence-RUN-attempt-ATTEMPT` holds
the new exact JAR, original captures, reports/logs, original fixture inputs and
the complete normal-stage bundle, including its earlier recovery bundle,
copied unchanged. Previous beta.2
results keep their original run, commit and JAR identity. They are not claimed
as full-archive beta.3 passes or evidence of the new layout. The class-byte
comparison is separately labelled; headless prior checks have no screenshot.

No full-pack, internet/proxy, other-resolution or physical power-loss coverage
is implied. No other mod, TEST/live installation, PC, default branch or release
is changed. Normal-size results above are complete stages of a later-failed
fixture run. The compact continuation still requires hosted execution and
original-artifact inspection. All 23 server-class entries and every other
non-UI packaged entry, except version metadata, match the verified beta.2 JAR.
