# Native restoration of one nested reference on exact beta.3

**Passed:** [run 47035380719, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47035380719),
tested commit `36f4726a24be4558d6a0562a57c2deeacb54b227` on
`codex/loot-recipe-manager-20261130`. The ordinary operator UI restored the
existing disabled parent reference. The next unopened selected chest matched
the earlier native baseline; the unrelated control and shared child table
stayed unchanged. The product JAR was unchanged.

## Exact package and single evidence artifact

| Identity | Value |
| --- | --- |
| Production file | `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar` |
| Bytes | `100002` |
| SHA-256 | `c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba` |
| Runtime | Minecraft `1.21.1`, NeoForge `21.1.249`, Java `21.0.13.1+2-LTS` |
| Artifact | `loot-recipe-manager-nested-restore-evidence-47035380719-attempt-1` |
| ZIP bytes | `19274199` |
| ZIP SHA-256 | `05c99f8b6280900a728d1a513efe5e30ae30eb70d435e8660801c2dd2f20ef6c` |
| Manifest SHA-256 | `55697155f322d60cffe463a990764aa90a908457332539e203dd318b6db780fd` |

The [named artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47035380719/artifacts/15684673448)
contains the exact JAR, six new unmodified native PNGs, server/client reports,
hosted logs, approved inputs and the complete accepted nested evidence from
run 47031865430 unchanged. All **464 listed checksums** matched after download,
with no unlisted payload files. `newNativeNestedRestoreChecksPassed` is true
and `validationErrors` is empty. Both real Minecraft processes checked the
JAR hash, class archive origins and class-resource bytes.

## Reused starting state and ordinary restoration

The earlier exact-candidate native baseline and disable already passed in
[run 47031865430](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47031865430),
commit `d664cb3e90312192f8a5ad1138e010611329b7bc`.
This continuation verified that bundle's 428 hashes and recreated only its
one public synthetic disable rule before the new disposable server's first
launch. It did not import a world, player files or private rules, and did not
repeat the baseline/disable or restart/persistence cases. The provenance and
complete reused slot observations are in `nested-restore-reference.json`.

The target remained `loot_recipe_manager_compat:stack_nested`, path
`pools/0/entries/0`, referencing `loot_recipe_manager_compat:selected`.
All six original lower-pack files were reused byte for byte. At startup,
the server confirmed the same disabled loaded parent, unchanged child/control
hashes, one saved rule and no pending transaction.

The level-2 Survival operator opened `/lootmanager`, typed the diamond
registry ID, selected the item and nested source through native rows,
clicked **Preview restore original**, reviewed the whole-reference scope
and clicked **Apply reviewed change**. Native search/navigation reopened
the resulting source. This used 12 native screen mouse hits, one operator
open command and zero direct fixture payload requests. No view was injected.

Exactly one manager reload settled. Server revision advanced from 2 to 3,
the only override was removed, and persisted/live rules agreed. The loaded
parent weight returned from 0 to its default 1, quality remained 0, and the
client reported original datapack behavior at the server's actual revision.

| Observation | Restored selected chest | Unrelated control chest |
| --- | --- | --- |
| Actual first-open contents | 3 diamonds, 0 emeralds | 1 diamond, 0 emeralds |
| All 27 slots | Exact prior baseline match | Exact prior baseline match |
| Slot SHA-256 | `dc88e538d8a9f27706824589830f5a9e16b83d71ff944ab0eddec9921eeed576` | `79c2af39bb2f79d0d5772317ec039ba6a11ed9ffa90bbd601c52d8cf73ba0a78` |

Both fresh chests were placed before the restore and retained their table
references and `LootTableSeed:42L` with no resolved `Items` until ordinary
first use. Four raw NBT witnesses establish initial and pre-open state.
The real client's rendered block hit and normal use-key input opened each
container. Two server container-open events consumed the unresolved table
references; server, client and screenshot-time observations matched all slots.
No direct generation, menu-open, container-fill or item-grant call replaced
gameplay. The first opened chest retained its contents while the control was
opened; empty inventory and cursor were preserved.

The restored parent hash returned to
`8762d9d05846fc6efef5ef3d85ddc1b0d4403d60970ab7ffc1618b127b3ecd28`.
The shared child remained
`ab48dd3594a793d2b86cb9b8e0f20514008215f0985ac5af0f0827fe3254d284`,
and the unrelated table remained
`459c015361f0401016a5b70c8044b9122cc16bc3039ff90d6380d8b3f1537cdf`.
Original loot/recipe resources and all loaded recipe IDs also matched the
accepted baseline. This is a fixed-seed eligible-case comparison, not an
odds estimate; the native UI retained its unknown nested-odds wording.

## Original captures and limits

All six originals were visually inspected at their original 1280×720 size,
GUI 640×360, under `screenshots/nested-restore/`. The manifest records each
PNG's hash, scenario, exact candidate, tested commit and real process/run.

| Original PNG | Scenario |
| --- | --- |
| `00-disabled-reference.png` | Actual existing disabled parent, weight zero |
| `01-restore-preview.png` | Native restoration scope, warning and reachable Apply |
| `02-restored-reference.png` | Original behavior and weight one after settled reload |
| `03-restored-unopened-world.png` | Fresh closed selected chest before native use |
| `04-restored-selected-open.png` | Native chest with three diamonds in baseline slots |
| `05-restored-control-open.png` | Native control with one diamond in its baseline slot |

Complete preview before/after entries are retained in the native view
metadata. Screenshots accompany the raw NBT and actual menu observations;
they do not establish first-open status by themselves. Reports are under
`results/nested-restore/`, with 137 server and 112 client fixture observations.
These counts are not additional unit tests.

Before starting, the chat was idle, there was no equivalent active or
assigned check, and existing proof covered only the nested disable. Only
the new restoration job ran on standard free GitHub-hosted `ubuntu-latest`.
Older native, headless and beta.2 evidence retains its actual run, package
and scope; headless-only results have logs and no screenshot.

The accepted disposable-client `earlyWindowControl=false` setting was reused.
Default early-window startup, private/full-pack Unyielding parity, arbitrary
seeds, conditional/scripted nesting and per-item child exclusions remain
outside this result. No product, dependency or resource change, TEST/live/PC
playtest, installation, paid runner, merge, release or default-branch change
was made. No raw player/world files, secrets or external assets were collected.
