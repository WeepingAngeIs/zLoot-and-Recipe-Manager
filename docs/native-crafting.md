# Native recipe application follow-up

## Checkpoint — December 2

The exact beta.3 normal and compact evidence is accepted. The additional
Survival crafting check below is prepared; a passing hosted result is not yet
claimed at this source checkpoint.

Candidate: `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar`,
100,002 bytes, SHA-256
`c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba`.
No production source or version changes are part of this follow-up. The hosted
launcher rejects any different production archive before starting Minecraft.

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
`loot-recipe-manager-crafting-evidence-RUN-attempt-ATTEMPT` artifact. Its nested
older results retain their original run, candidate and scope. Earlier headless
checks have logs/results and no screenshot.

## Trigger and limits

The existing `world-visible-editor.yml` workflow has a narrow `native-crafting`
job. A reviewed `[panel-only] [crafting-only]` commit selects this job and skips
the compact job and the four older matrices. The declared dispatch also has an
explicit scenario selector. No blind trigger retry is part of this plan.

This is ordinary synthetic recipe application, not private full-pack parity,
Jail/Storage compatibility, a new restart matrix or a deployment. TEST, live,
Anya's PCs, other mods, default branch, releases and repository visibility stay
untouched.
