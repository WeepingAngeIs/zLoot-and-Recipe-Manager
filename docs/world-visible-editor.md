# World-visible editor follow-up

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

Sixteen planned original native PNGs cover:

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

## Evidence and limits

One artifact `loot-recipe-manager-panel-evidence-RUN-attempt-ATTEMPT` holds
the new exact JAR, original captures, reports/logs, original fixture inputs and
the complete earlier recovery bundle copied unchanged. Previous beta.2
results keep their original run, commit and JAR identity. They are not claimed
as full-archive beta.3 passes or evidence of the new layout. The class-byte
comparison is separately labelled; headless prior checks have no screenshot.

No full-pack, internet/proxy, other-resolution or physical power-loss coverage
is implied. No other mod, TEST/live installation, PC, default branch or release
is changed. This file records the prepared check; results require completed
hosted execution and original-artifact inspection.
