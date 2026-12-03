# Saved loot override after a normal dedicated restart on exact beta.3

**Passed:** [run 47020436328, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47020436328),
tested commit `648ede48f93589c714b96646eed7dd498cf2822c` on
`codex/loot-recipe-manager-20261130`. The existing selected-table disable
survived a normal dedicated-server shutdown and reopening the same disposable
save. A fresh client displayed the saved restriction and opened the two
previously unopened chests through the native gameplay path.

## Exact package and original evidence

| Identity | Value |
| --- | --- |
| Production file | `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar` |
| Bytes | `100002` |
| SHA-256 | `c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba` |
| Runtime | Minecraft `1.21.1`, NeoForge `21.1.249`, Java `21.0.13.1+2-LTS` |
| Evidence artifact | `loot-recipe-manager-chest-restart-evidence-47020436328-attempt-1` |
| Artifact ZIP bytes | `17247569` |
| Artifact ZIP SHA-256 | `561e2a8591406e223f324c052ea45d83c89c52a2b128f9e1720ff37451bc916a` |
| Manifest SHA-256 | `9b71529b161d3ce553751802359537079b8e8825435405f80ecce7a723c79a7f` |

The [single consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47020436328/artifacts/15679330942)
contains the identical candidate, five new original PNGs, both phases' actual
server/client reports and logs, the synthetic checkpoint and the complete
accepted native-chest bundle from run 47006972673 unchanged. All **391 listed
file checksums** matched after download, with no unlisted payload files.
`newNormalChestRestartChecksPassed` is true and `validationErrors` is empty.
All five new original captures were visually reviewed.

All four Minecraft JVMs verified the exact production archive, class origins
and class-resource bytes. Production source, dependency pins and original
fixture resources were unchanged. Builds and game execution used only the
existing standard free GitHub-hosted workflow; the earlier chest matrix,
native crafting, compact and other regression jobs were skipped.

## Observed persistence and native gameplay

| Check after reopening the same save | Observed result |
| --- | --- |
| Saved manager override | Exactly one disable for `loot_recipe_manager_compat:selected`, `pools/0/entries/0` |
| Loaded selected entry | Weight `0`, quality `0`; editor says `disabled by manager` |
| Fresh selected chest, seed `42` | `0` diamonds and `3` emeralds |
| Fresh unrelated control, seed `42` | `1` diamond and `0` emeralds |
| Original resources and recipes | Loot resource hash, recipe resource hash and loaded recipe-ID hash unchanged |
| Synthetic player | Same saved identity; inventory and cursor remain empty |
| Transaction state | No pending journal or editor lock; no new edit after restart |

The persisted `rules.json` SHA-256 before shutdown and after restart is
`48f21512649a4aa3cbc5b7f7ed79226f1cd361b127267ef4753a4c0985e4448a`.
The actual loaded selected/control table hashes also match across the restart.
The new editor's revision matches its new server's revision; revision numbers
are local to each process and are not asserted to persist across shutdown.

The first server placed exactly two synthetic single chests, using the
already-approved selected and unrelated tables. The native editor previewed
and applied one selected-entry disable. Neither chest was opened in this
phase. Both client and server then exited, with the server performing its
normal player/world save and emitting `ServerStoppedEvent`.

The orchestration recorded the stopped save's `level.dat`, region-file and
rule-file hashes and verified they had not changed before relaunching the
same server directory. No world replacement, rule reconstruction or backup
restore occurred. The new server placed **zero** chests and verified the
original platform and saved chest block entities. Four distinct process
identities establish that both server and client JVMs restarted.

Eight raw NBT witnesses cover both chests at initial placement, before normal
stop, after reopening the save, and immediately before native first use.
Each retained its original table reference and nonzero seed, with no resolved
`Items` field; the raw NBT hashes matched across those boundaries. No inventory
inspection or loot-generation call resolved the chests early.

The fresh client read the actual server editor state without another edit,
then used the renderer's real block target and ordinary use-key input to open
each chest. Two actual `PlayerContainerEvent.Open` events identified the saved
block entities and consumed their loot-table references. All 27 server and
client menu slots agreed with each other and with the already accepted
disabled-selected/control observations from run 47006972673. Native Escape
closed each menu without moving items, and the first opened contents remained
unchanged when the control was opened. The second server also stopped normally.

This is one deterministic behavior comparison at seed 42 with zero luck and
the existing synthetic tables. There was no seed search or probability
estimate. The before/disable/rollback matrix, recipe checks and compact
screenshots were reused rather than repeated.

## Original captures and machine-readable records

All five originals are unmodified 1280×720 captures at GUI size 640×360, under
`screenshots/chest-restart/` in the artifact. The manifest associates every
capture with this run, tested commit, exact package and actual process phase.

| Original PNG | Scenario |
| --- | --- |
| `00-saved-source-entry.png` | Native editor after saving the disable, before normal shutdown |
| `01-restarted-source-entry.png` | Fresh client displays the saved restriction from the restarted server |
| `02-restart-unopened-world.png` | Original world view targeting the still-unopened selected chest |
| `03-restart-selected-open.png` | Native first open after restart: three emeralds, no diamonds |
| `04-restart-control-open.png` | Native first open of the unaffected control: one diamond |

The checkpoint, orchestration, runtime identities, normal-stop records and
server/client reports are in `results/chest-restart/`. Screenshots record the
native editor and chest views. Process shutdown, save continuity and unopened
status are established by the corresponding logs, hashes, NBT witnesses and
events; no screenshot is claimed to depict shutdown itself. Earlier headless
checks retain logs/results and no screenshot. Older visual demos and beta.2
checks retain their actual run and package scope.

## Bootstrap limitation and retained failed attempt

[Run 47019364840](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47019364840),
commit `f6934811a706129e935a15ddbe40f5e034cfcca1`, saved the override and
successfully reopened the server with the same rules and unresolved chests.
Its second client then failed before mod initialization in NeoForge's early
display window with `FileSystemNotFoundException`. That run did not verify
post-restart native gameplay. Its [diagnostic artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47019364840/artifacts/15677289768)
retains the logs/reports and its one original pre-shutdown editor capture;
there is no second-client screenshot.

The successful continuation changed only the fixture orchestration/collector:
the disposable second client's `config/fml.toml` sets
`earlyWindowControl = false`, following the
[documented NeoForge early-display workaround](https://docs.neoforged.net/user/docs/faq/#early-display-errors).
The actual final config is retained under
`inputs/disposable-client-launch/fml.toml`; orchestration separately labels
the hash of its one-line prelaunch form. The launcher log confirms that the
early window was disabled. No production JAR, server setting or dependency
was changed. Default early-window startup on the second client is **not
certified** by this successful gameplay result.

Only this one saved synthetic restriction and control were exercised. There
is no claim of private/full-pack Unyielding parity, exhaustive seeds,
conditional/scripted loot, double chests, online/proxy compatibility or
abrupt-failure recovery on beta.3. No raw world/player files were exported.
No TEST/live/PC test, installation, paid runner, merge, release or
default-branch change was part of this continuation.
