# Native recipe application follow-up

## Checkpoint — December 2

**The exact beta.3 native Survival crafting follow-up passed on its first
hosted run, [46991214012, attempt 1](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46991214012).**
Tested commit: `94a8be97bdcc0c66df97c7ea484b500ec2a8b7c2`.
The accepted normal/compact evidence was reused unchanged. Its jobs and the
four older matrices skipped this commit; no passing visual check was repeated.

Candidate: `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar`,
100,002 bytes, SHA-256
`c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba`.
No production source or version changes are part of this follow-up. The hosted
launcher rejects any different production archive before starting Minecraft.

The [named consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46991214012/artifacts/15664762622)
is `loot-recipe-manager-crafting-evidence-46991214012-attempt-1`, ZIP
15,250,253 bytes, SHA-256
`66110e4909a5f7cbaabc86566941da7261c1937fd44e22d6fa397df1d90a79b5`.
All **320 listed file checksums** matched after download. The hosted manifest
reports `newCraftingChecksPassed: true` and no validation errors. All nine new
original PNGs were visually reviewed. Native vanilla advancement/recipe toasts
remain in the original baseline captures.

Both packaged runtime identity reports prove Minecraft 1.21.1, NeoForge
21.1.249, Java `21.0.13.1+2-LTS` and the exact production JAR above, with class
origins and bytes matching their archives. Server and client were separate
processes connected over loopback TCP. The declared `push` event created the
run at 17:04:42 and it completed at 17:07:36 on December 2 (UTC−06:00).

## Observed result

The real client performed **28 accepted native inventory mouse clicks**. All
15 ordered client/server observations agreed. Exactly five server crafting
events occurred: diamond, nine nuggets, nine nuggets, diamond, nine nuggets.
The disabled result-slot click produced no crafting event, no output and no
ingredient consumption; the unused echo shard was returned through the native
inventory slots.

| Completed stage | Echo shards remaining | Diamonds owned | Iron ingots remaining | Nuggets owned |
| --- | ---: | ---: | ---: | ---: |
| Explicit fixture setup | 2 | 0 | 3 | 0 |
| Baseline selected recipe and vanilla control crafted | 1 | 1 | 2 | 9 |
| Disabled selected attempt and vanilla control crafted | 1 | 1 | 1 | 18 |
| Rolled-back selected recipe and vanilla control crafted | 0 | 2 | 0 | 27 |

The rule count transitioned 0 → 1 → 0, and the selected recipe was available
→ unavailable → available on both server and client. The server rejected
the disabled craft through its ordinary empty result slot. The manager's
disable and rollback operations themselves preserved the complete inventory
hash. Only intentional native crafting consumed ingredients and produced items.

The unrelated control was `minecraft:iron_nugget`, with original source hash
`237e365743eb8b4b8d7e46d4f4ff76ce28e6e02e61e451c808dec14380f81703`.
All unrelated loaded recipe IDs retained hash
`ff12e1ce56c74bbe25a8309aa2e99516d9e24dabd27c984df20f367963a0c9ef`;
the complete original recipe JSON map retained hash
`f786917be1571fd8e4e3c3d3068c1b2cb9b683814f7e7d6daed6f35e56ba6c54`.
The positive control was actually crafted in all three states. Saved and
loaded rules agreed, with no pending journal or editor lock, and normal
client departure and server shutdown completed.

## Evidence audit and scope

[Accepted run 46946564969](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46946564969)
and its unchanged normal-stage evidence prove recipe lookup/assembly,
authoritative disable/rollback and recipe synchronization. They do not record
native Survival inventory clicks taking a crafted result and consuming its
ingredient. The server's earlier `craftingMatches` field comes from loaded
recipe matching/assembly, rather than a player taking the result slot.

This single continuation uses the existing original compatibility recipe
`loot_recipe_manager_compat:diamond`: one vanilla echo shard yields one
vanilla diamond. The unrelated positive control is the loaded vanilla
iron-ingot to nine iron-nuggets recipe, discovered through the actual recipe
manager. No Jail, Storage, private pack input, new dependency or external
asset is used. The runtime remains Minecraft 1.21.1 / NeoForge 21.1.249 /
Java 21 on the approved free standard GitHub-hosted disposable fixture.

## Native path and authoritative witnesses

One explicit setup gives the otherwise empty synthetic Survival player two
echo shards and three iron ingots. Thereafter, all item movement uses the
actual vanilla inventory screen's mouse callbacks over the real dedicated
connection. The fixture does not fabricate result-slot packets, edit the
inventory again, invoke recipe assembly to grant items or directly change
manager rules. Manager preview, Apply, backup selection and rollback use the
real production screen and protocol.

| Stage | Selected synthetic recipe | Unrelated vanilla control |
| --- | --- | --- |
| Before restriction | Native result take consumes one echo shard and grants one diamond | Native take consumes one ingot and grants nine nuggets |
| After server-authoritative disable | Native empty-result click grants nothing and consumes nothing; ingredient is returned | Same native ingot/nugget behavior |
| After reviewed backup rollback | Native result take again consumes one echo shard and grants one diamond | Same native ingot/nugget behavior |

Fifteen ordered server observations are matched against independently read
client menu, cursor, owned-item counts, inventory hash and synchronized recipe
IDs. Actual server crafting events must show exactly two diamond crafts and
three nine-nugget crafts. The final inventory must contain two diamonds and
27 nuggets, with no remaining fixture ingredients. The manager disable and
rollback operations themselves must leave the inventory unchanged.

The unrelated loaded recipe ID set and all original recipe JSON must retain
their hashes. Only the requested recipe may have a manager override. Saved
rules must match loaded rules, with no transaction journal or editor lock.

Nine new original 1280×720 native crafting PNGs cover selected result/input,
actual output taken, the disabled empty-result click and the unchanged
control across all three stages. Compact screenshots and previously passing
matrices are not repeated. The complete accepted panel artifact is pinned by
manifest SHA-256
`6170b678c80807531589ea59a524af65e9145e34451668f3f3c0fe361a54ab4a`,
with all 290 listed checksums verified and copied unchanged into the new named
`loot-recipe-manager-crafting-evidence-46991214012-attempt-1` artifact. Its nested
older results retain their original run, candidate and scope. Earlier headless
checks have logs/results and no screenshot.

## Original capture index

All new captures below belong to run `46991214012`, tested commit
`94a8be97bdcc0c66df97c7ea484b500ec2a8b7c2`, and the exact candidate above.
They are under `screenshots/crafting/` in the named artifact. These native
vanilla inventory frames prove crafting behavior; the mod-owned panel's
world-visibility proof remains in the unchanged prior evidence.

| Original PNG | Observed scenario |
| --- | --- |
| `00-baseline-selected-grid.png` | Echo shard placed normally; diamond result available |
| `01-baseline-selected-taken.png` | Result taken; one diamond owned, one echo shard consumed |
| `02-baseline-control-grid.png` | Vanilla iron-ingot recipe offers nine nuggets |
| `03-disabled-selected-grid.png` | Same echo-shard input; server-authoritative result is empty |
| `04-disabled-selected-click.png` | Native empty-result click creates no output or consumption |
| `05-disabled-control-grid.png` | Unrelated vanilla recipe remains usable while selected recipe is disabled |
| `06-restored-selected-grid.png` | After reviewed rollback, same input again offers a diamond |
| `07-restored-selected-taken.png` | Second native diamond craft consumed the remaining echo shard |
| `08-restored-control-grid.png` | Unrelated vanilla recipe remains usable after rollback |

`results/crafting/server-crafting.json` records the actual server slots,
owned counts, source hashes and crafting events. `client-crafting.json`
records independent client observations and native click coordinates. The
same folder contains the packaged identities and orchestration/shutdown
reports. Complete accepted panel evidence is copied unchanged under
`prior-green/46946564969-attempt-1/`, preserving the normal parent's later
fixture failure and all nested older candidate scopes.

## Trigger and limits

The existing `world-visible-editor.yml` workflow has a narrow `native-crafting`
job. A reviewed `[panel-only] [crafting-only]` commit selects this job and skips
the compact job and the four older matrices. The declared dispatch also has an
explicit scenario selector. No blind trigger retry is part of this plan.

This is ordinary synthetic recipe application, not private full-pack parity,
Jail/Storage compatibility, a new restart matrix or a deployment. TEST, live,
Anya's PCs, other mods, default branch, releases and repository visibility stay
untouched.
