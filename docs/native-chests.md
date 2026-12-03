# Native fresh chest opening on exact beta.3

**Passed:** [run 47006972673, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47006972673),
tested commit `a697e6e6abf0d82c76f02a4217d0ce8921cc7388` on
`codex/loot-recipe-manager-20261130`. Only the new native chest job ran;
recipe, compact and previous matrices were skipped.

## Exact candidate and original evidence

| Identity | Value |
| --- | --- |
| Production file | `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar` |
| Bytes | `100002` |
| SHA-256 | `c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba` |
| Runtime | Minecraft `1.21.1`, NeoForge `21.1.249`, Java `21.0.13.1+2-LTS` |
| Evidence artifact | `loot-recipe-manager-chest-evidence-47006972673-attempt-1` |
| Artifact ZIP bytes | `16352999` |
| Artifact ZIP SHA-256 | `66fa789d11630feb96b86622dc3b439f93d026cd4cc099e7bbb76b95c5832ed0` |
| Manifest SHA-256 | `26a9018dec2c8b944231ec5794a9a7542a4cdaa506f7c879a9efa565afa867f0` |

The [single consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47006972673/artifacts/15672866817)
contains the exact candidate, nine new original PNGs, server/client reports,
hosted logs and the unchanged accepted crafting bundle from run 46991214012.
That prior bundle retains the normal/compact and earlier evidence with its
original run, candidate and scope labels. All **350 listed file checksums**
matched after download. `newNativeChestChecksPassed` is true and
`validationErrors` is empty. Every new original screenshot was visually reviewed.

Both actual Minecraft processes verified the production archive hash, class
origins and class-resource bytes. Server and client ran in separate JVMs with
an ordinary loopback TCP connection on the standard free GitHub-hosted runner.
Production source, dependencies and approved table JSON were unchanged.

## Observed first-open results

| State | Fresh selected chest | Fresh unaffected control | Manager rule count |
| --- | --- | --- | --- |
| Before disable | 3 diamonds, 0 emeralds | 1 diamond | 0 |
| Selected diamond entry disabled | 0 diamonds, 3 emeralds | 1 diamond | 1 |
| After reviewed backup rollback | 3 diamonds, 0 emeralds | 1 diamond | 0 |

All 27 slot item IDs/counts in the restored selected chest matched the baseline
exactly. All three control chests matched each other's slots. Previously opened
chest contents were retained unchanged throughout subsequent edits and opens.
No items were transferred, supplied to the player, or removed from inventory;
the synthetic Survival inventory and cursor remained empty.

Only `loot_recipe_manager_compat:selected`, entry `pools/0/entries/0`, was
disabled. The existing `loot_recipe_manager_compat:unrelated` table was the
unaffected positive control. All original loot and recipe resource hashes and
all loaded recipe IDs remained unchanged. The fixture did not repeat recipe
crafting or compact-panel verification.

## First-open proof and deterministic method

The fixture placed six distinct single chests on an original vanilla platform
before any edit. The three selected chests referenced the same approved selected
table; the three control chests referenced the same existing unrelated table.
Every chest used the predeclared nonzero `LootTableSeed:42L`.

Twelve raw NBT witnesses record the six containers at placement and again
immediately before their native first use. Each still contained its exact
`LootTable` and `LootTableSeed`, with no resolved `Items` field. The pre-open
NBT matched its initial hash. The observer did not read inventory slots,
call `isEmpty`, fill a container, or invoke loot generation before opening.

Fixture control positioned the synthetic player and aimed its camera. The
client then waited for the renderer's real block hit result at the intended
chest and queued the ordinary use-key click. It did not inject the hit result,
fabricate an interaction packet, or directly open a menu. All six interactions
hit the chest's north face at approximately 2.727 blocks.

Six actual server `PlayerContainerEvent.Open` events identified the expected
chest block entities. Each unresolved loot-table reference was consumed by the
native first open. The server's block contents, server menu slots, client menu
slots and screenshot-time observations agreed. Native Escape closed each menu
without moving items. Source disable and backup rollback used the production
editor's native preview, Apply and backup controls over the real connection.
Each completed reload had matching persisted/loaded rules, no pending journal
and no edit lock. The server stopped normally after the scenario.

This is a deterministic behavior comparison using one fixed seed. There was
no seed search, sampling for odds, or probability estimate. Matching assumes
the same table per group, the same zero-luck player and these approved tables'
absence of conditions, functions and position dependencies. It does not
generalize those assumptions to other loot mechanics.

## Original captures

All files below are unmodified 1280×720 native captures at GUI size 640×360
under `screenshots/chests/` in the named artifact. Their SHA-256 values and
source/run/candidate linkage are in `manifest.json` and `SHA256SUMS.txt`.

| Original PNG | Scenario |
| --- | --- |
| `00-baseline-unopened-world.png` | Closed selected chest before native first use |
| `01-baseline-selected-open.png` | Native chest screen with three diamonds |
| `02-baseline-control-open.png` | Native control chest screen with one diamond |
| `03-disabled-unopened-world.png` | Different fresh selected chest after server-authoritative disable |
| `04-disabled-selected-open.png` | Native chest screen with three emeralds and no diamonds |
| `05-disabled-control-open.png` | Fresh control still contains one diamond |
| `06-restored-unopened-world.png` | Different fresh selected chest after reviewed rollback |
| `07-restored-selected-open.png` | Three diamonds restored to exactly the baseline slots |
| `08-restored-control-open.png` | Fresh control again contains its unchanged diamond |

The raw unopened witnesses and actual behavior results are in
`results/chests/server-chests.json`; native input traces and synchronized menu
observations are in `results/chests/client-chests.json`. Screenshots alone do
not establish that a chest was unopened; the corresponding NBT, event and
slot observations establish that connection.

## Iteration, reuse and remaining scope

[Run 47006582007](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47006582007),
commit `af862330e1c804fb35ca8f754e45d0104686f7a9`, failed while compiling the
new fixture because two hash helpers omitted checked-exception declarations.
Its [diagnostic artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47006582007/artifacts/15672871062)
contains compile logs/results and **no screenshot**; Minecraft never launched.
The successful commit changed only those fixture exception declarations and
their caller. It did not change the production package or retry any passing
gameplay case.

The new rendered scenario closes the ordinary fresh-chest interaction gap left
by run 46946564969's server loot-generation check. That older headless/generation
evidence retains its actual method; these images are not relabeled as captures
of it. Earlier headless results have logs/results and no screenshots, while
separate visual demos and beta.2 matrices keep their original scope.

Only the already-approved synthetic tables were exercised. There is no claim
of private/full-pack Unyielding parity, online/proxy compatibility, conditional
or scripted chest coverage, double-chest behavior, or exhaustive seeds. No new
recipe, loot resource, feature, live/TEST change, local game test, installation,
paid runner, default-branch change, merge or release was introduced.
