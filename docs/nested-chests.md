# Native nested-reference edit on exact beta.3

**Passed:** [run 47031865430, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47031865430),
tested commit `d664cb3e90312192f8a5ad1138e010611329b7bc` on
`codex/loot-recipe-manager-20261130`. One existing supported parent
`minecraft:loot_table` reference was disabled through the actual operator
screen. A matching fresh chest became empty; the independent control and
shared child table stayed unchanged. The production JAR was not changed.

## Exact package and evidence

| Identity | Value |
| --- | --- |
| Production file | `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar` |
| Bytes | `100002` |
| SHA-256 | `c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba` |
| Runtime | Minecraft `1.21.1`, NeoForge `21.1.249`, Java `21.0.13.1+2-LTS` |
| Evidence artifact | `loot-recipe-manager-nested-chest-evidence-47031865430-attempt-1` |
| Artifact ZIP bytes | `18370490` |
| Artifact ZIP SHA-256 | `3b383b7a40221dfc526c79fa0ba8c4ea4510ff730840e98054b72499811ad261` |
| Manifest SHA-256 | `98ea7ec73dc1cfe910525a9556e0d4954eadc7f1eb2f680cec8e606708483f0d` |

The [single named artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47031865430/artifacts/15684455520)
contains the exact candidate, eight new original PNGs, server/client reports,
hosted logs, approved input provenance and the entire accepted restart bundle
from run 47020436328 unchanged. All **428 listed file checksums** matched after
download, with no unlisted payload files. `newNativeNestedChecksPassed` is true
and `validationErrors` is empty. All eight new originals were visually reviewed.
Both Minecraft processes verified the production archive hash, class origins
and class-resource bytes against the same delivered JAR.

## One supported edit and actual first-open results

The target was `loot_recipe_manager_compat:stack_nested`, entry
`pools/0/entries/0`, which refers to `loot_recipe_manager_compat:selected`.
Disabling this parent reference affects all output through that reference.
It does not disable the shared child table or provide a per-item exclusion
inside the child. The native source and preview explain that scope.

| State | Fresh chest using the nested table | Fresh independent control |
| --- | --- | --- |
| Before the edit | 3 diamonds, 0 emeralds | 1 diamond |
| Parent reference disabled | Empty: 0 diamonds, 0 emeralds | 1 diamond in the same slot |

All four containers used fixed `LootTableSeed:42L` and the same zero-luck
Survival actor. They were distinct single chests, all placed before the edit.
Eight raw NBT witnesses record each chest at placement and again immediately
before native first use. Every witness retained its expected table and seed,
without resolved `Items`; the raw hashes matched between those boundaries.

The operator opened `/lootmanager`, typed the diamond registry ID through the
native text input, selected the item row and nested source row, reviewed the
native preview and clicked Apply. The fresh source view was reached through
native search and row navigation again. The client recorded **12 native
screen mouse hits**, one normal operator-open command and **zero direct
fixture payload requests**. Production UI callbacks handled the requests;
no view was injected and no direct client-to-server test bridge was used.

One manager reload settled after Apply. The actual loaded nested reference
changed from weight 1 to weight 0, with quality 0; the displayed source state
and server revision agreed. Only the exact parent-reference disable rule
existed. The child table's loaded hash remained
`ab48dd3594a793d2b86cb9b8e0f20514008215f0985ac5af0f0827fe3254d284`;
the independent control's loaded hash remained
`459c015361f0401016a5b70c8044b9122cc16bc3039ff90d6380d8b3f1537cdf`.
Original loot/recipe resource hashes and all loaded recipe IDs were unchanged.

The client used each chest's real rendered block target and ordinary use-key
input. Four actual server container-open events identified the expected block
entities and consumed their unresolved loot-table references. All 27 server,
client and screenshot-time slots agreed. No direct loot-generation, menu-open,
container-fill or item-grant call substituted for gameplay. Native Escape
closed each menu without transfers. Previously opened contents, empty player
inventory and empty cursor were retained throughout the edit and later opens.

This is a deterministic comparison for one eligible reference and fixed seed,
not an odds estimate. The UI retained its explicit unknown-odds wording for
nested sources. No sampling or seed search was performed.

## Original captures

The eight originals are unmodified 1280×720 native captures at GUI size
640×360 under `screenshots/nested-chests/`. The manifest links each original
and its hash to this run, tested commit and actual client process.

| Original PNG | Scenario |
| --- | --- |
| `00-baseline-selected-open.png` | Native first open through the nested reference: three diamonds |
| `01-baseline-control-open.png` | Native independent control before edit: one diamond |
| `02-nested-reference-entry.png` | Supported entry's whole-reference scope and native actions |
| `03-nested-disable-preview.png` | Scrolled native preview: scope, progression warning and reachable Apply |
| `04-nested-source-disabled.png` | Actual server-authoritative disabled nested source, weight zero |
| `05-disabled-unopened-world.png` | Fresh closed selected chest targeted after the edit |
| `06-disabled-selected-open.png` | Native first open after reference disable: empty chest |
| `07-disabled-control-open.png` | Native independent control after edit: unchanged diamond |

Complete before/after entry JSON and preview text are retained in the captured
native view metadata; the scrolled preview image shows its final scope and
warning section. First-open status is established by the matching raw NBT,
events and menu observations, not by screenshots alone. Records are under
`results/nested-chests/`; the server and client contain 228 and 142 recorded
checks respectively. These are fixture observations, not new unit-test counts.

## Input provenance, reuse and limits

All six lower-pack files match the original public stack fixture accepted in
[run 46848893416](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46848893416),
commit `412349165c67ffaf3ab8196a3120b419b8591ece`, byte for byte. The nested
resource's raw SHA-256 is
`ce6ba5be08d8137aa40bb0da3b66b753b5bf1a46dd02171c3e37879e474e9b74`;
its original canonical JSON hash is
`877daa7f62f2e22fff80371fb950f125fde248a44c33d01f4545af5ef696acd5`.
The old stack result retains its beta.2 scope. No new loot/recipe resource or
private pack input was introduced by this continuation.

Before starting, this chat and the repository had no equivalent active or
assigned check. Only the new nested-reference job ran. Restart/persistence,
rollback, recipe, compact, precedence and earlier direct-entry matrices were
reused rather than rerun. Earlier headless checks have logs/results and no
screenshot; earlier demos and failed attempts retain their own run and scope.

The disposable client reuses `earlyWindowControl=false` from the accepted
restart fixture. Its actual config and declared scope are in the artifact.
Default early-window startup remains outside this gameplay result. This case
does not certify full-pack Unyielding parity, private loot, conditional or
scripted nested mechanics, cycles, double chests, per-item child exclusions,
online/proxy behavior or arbitrary seeds. No raw world/player files, secrets
or external assets were collected. No TEST/live/PC playtest, installation,
paid runner, default-branch change, merge or release occurred.
