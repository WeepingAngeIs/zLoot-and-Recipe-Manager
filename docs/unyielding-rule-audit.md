# Unyielding recipe and loot source audit

Audit date: 2026-11-30. This is a read-only audit of supplied snapshots. **The current live server's enabled datapacks, priority order, configs and mod hashes have not been captured, so no automatic migration or historical rule import is approved by this evidence.** The editor should start with no override rules and preserve the server's active resources.

## Source status and provenance

The most recent supplied complete pack snapshot found is **Cobblemon Unyielding 1.0.15**, uploaded 2026-11-27. Its manifest specifies Minecraft **1.21.1** and **NeoForge 21.1.249**. The accompanying 1.0.14 snapshot is available for comparison. Library identities on the already materialized files match the search results. Relevant source bytes were read directly from the archives, not inferred from historical discussion.

| Source | Bytes | SHA-256 |
| --- | ---: | --- |
| Cobblemon Unyielding-1.0.15.zip | 315728085 | `a8675046c89baef05428269218160e121f1452e7bf6c7ce07f1cb1b171dcc27e` |
| Cobblemon Unyielding-1.0.14.zip | 315700449 | `e8ca8063be848a7e7658eb7bc8cd0dc08da06cf5b8e33f7fe7e3ddac23f5e0a0` |
| 1.0.15: overrides/datapacks/DungeonCrawl_Modded_Loot.zip | 18848 | `f562e44ed223614cc554139f922af37739dcb465a314f48ea7d1aa2303792038` |
| 1.0.15: overrides/datapacks/wda_loot_balance_1_21_1.zip | 128861 | `9d0666aa090f931ea54e70a121db75534d6e8f040289730e51c8c0727dabcde5` |
| Historical CU-Balance.zip, uploaded 2026-11-11 | 202098 | `32e6f653ac04c97d3c7d8b53b038a901d2a13a9ff4aed0c8d727392318cd74e1` |
| Historical Cobblemon-Unyielding-Restricted-Recipes.zip | 4981 | `a7d08c4080dbbaf035c02f6d432ba216dc9536fff233617fe2e3bef5a5705cff` |
| Historical Cobblemon-Unyielding-Restricted-Recipes(1).zip | 4981 | `a7d08c4080dbbaf035c02f6d432ba216dc9536fff233617fe2e3bef5a5705cff` |

The source manifest `unyielding-rule-provenance.json` includes hashes for the nested tags, relevant configs and quest chapters. All bundled datapacks are byte-identical between the 1.0.14 and 1.0.15 snapshots. The two separate historical restricted-recipe ZIPs are byte-identical to each other.

The connected server status was observed running on 2026-11-30. The read-only bridge exposes only status and selected logs/crash reports; it does not expose config or datapack bytes. A log/status check cannot prove that these uploaded snapshots match the running server. No live or TEST files were changed.

## Historical examples checked against actual bytes

| Requested historical example | Latest pack snapshot evidence | Historical artifact evidence | Safe action now |
| --- | --- | --- | --- |
| Wickpiercer chest behavior | Absent from both custom unique-weapon tags in the bundled Dungeon Crawl and WDA packs. | Absent from both equivalent tags in historical CU-Balance.zip. | Preserve. This does not prove all other sources are removed. |
| Waxweaver chest behavior | **Present** in both bundled custom unique-weapon tags. | **Absent** from both equivalent tags in historical CU-Balance.zip. | Preserve the actual loaded resources; do not import the older removal automatically. |
| Twilight Forest Charm of Life II | No restricted-recipe datapack is bundled in the 1.0.15 datapack directory. | Both historical restricted-recipe ZIPs contain `data/twilightforest/recipe/charm_of_life_2.json` with a `neoforge:false` load condition. | Do not enable or disable it automatically. Confirm the running resource stack. |
| Ars Charm of Second Wind | No matching rule found in inspected bundled configs/datapacks. | No matching entry exists in either retrieved restricted-recipe ZIP. | The historical request is not evidence of a currently applied rule. |
| Ars Thread of Undying | No matching rule found in inspected bundled configs/datapacks. | No matching entry exists in either retrieved restricted-recipe ZIP. | The historical request is not evidence of a currently applied rule. |

The 1.0.15 datapack directory does **not** contain `CU-Balance.zip`, either restricted-recipe ZIP, or a `no_wickpiercer` pack. This is a statement about that supplied export only; world-specific enabled packs may differ. Also, `cubalance-common.toml` is a distinct config present in the export, not proof that the historical CU-Balance datapack is active.

## Discoverable loot mechanisms and odds

Dungeon Crawl's supplied custom unique pool occurs in all six chest tables: stage 1 through stage 5 and treasure. Each uses one roll, one expanded item-tag entry and a pool-level random-chance condition. The tag `dc_modded_loot:unique_weapons` has 58 declared optional item IDs, `replace:false`, and includes Waxweaver. The chance to reach that pool is respectively **0.2%, 0.4%, 0.8%, 1.5%, 3%, and 4.5%**. These are chances to select from the resolved unique pool, **not per-weapon probabilities**.

The WDA pack contains 160 loot-table JSON resources, including 141 WDA chest tables and helper tables. Its unique tag is used by 136 pools: 90 at 0.03%, 42 at 0.10%, and 4 at 0.20% pool-level chance. `wda_balance:simply_unique` has 113 declared optional item IDs, `replace:false`, and includes Waxweaver. Five wrapper chest tables do not directly carry a unique pool. A UI must follow nested-table references without pretending the wrapper is an independent additional roll.

A per-item calculation would need the **resolved, merged runtime tag**, not the count declared in the ZIP: optional missing items and other packs can change membership. Under the specific assumptions of one independent pool roll, uniformly weighted resolved tag members, no other altering functions/modifiers, and N actual members, the selected item's contribution from that one pool is the pool-condition probability divided by N. This audit does not assert a total container probability or runtime resolved N.

`overrides/config/simplyswords/loot.toml` has SHA-256 `77b9e3efe29976d8872da97b057451f2b7693cf3abbdebf3d80a0ed813f7d546`. It enables loot drops and villages, has `disabledUniqueWeaponLoot=[]`, and configures unique soft/hard pity and tablet hard pity. The unique table weight is 0.05, soft pity starts at 25 with increment 0.2, and hard pity is 75. These are **mod-specific configuration values, not generic vanilla relative weights or independently verified probabilities**. They require an explicit Simply Swords adapter and actual-version behavior verification. Keep them read-only otherwise.

## Progression evidence

Both packaged FTB Quests and Unyielding quest chapters reference Waxweaver as item task `5B1E87DC19A42BE1` and Wickpiercer as task `527C087910543665`. Packaged language text also describes a Gloampiercer transformation involving Wickpiercer. These are concrete reasons to warn before removing accessible sources. The audit does not establish which quest system or chapters are active on the live server. Do not modify quest eligibility, grant items, or rewrite player progress.

## Consolidation boundaries

**Potential future migration candidates, after live-source verification and behavior parity tests:** ordinary recipe disables by exact recipe ID; explicit vanilla loot item entries and supported weights in exact table/pool/entry scopes; supported tag-member overrides that preserve every other tag member and correctly show all affected callers. The 18 historical restricted recipes use false load conditions; a recipe already disabled externally must be distinguished from one disabled by this manager. Removing a manager override should not resurrect an externally disabled recipe.

**Keep separate for now:** Simply Swords pity/runtime loot, quest engines, Cobblemon reward eligibility, raid rewards, armor and IV balancing, Apotheosis affix injection/rarity logic, mod-specific brewing mixes, and unrecognized loot functions/modifiers. Historical CU-Balance.zip combines WDA/DC loot, 27 Apotheosis recipe resources, affix modifier rules, Apotheosis rarity resources, Lightman's Currency loot, Loot Integrations tags and brewing changes. It cannot safely be removed wholesale because an editor handles a subset.

The DC/WDA overrides are already datapacks, so consolidating their supported rules does not remove a JAR. The separate `cubalance-common.toml` covers armor strength and Raid Den IVs; that functionality is outside generic recipe/loot editing. No existing JAR or datapack is recommended for immediate removal on this evidence.

## Remaining evidence needed

To certify a migration, capture the current server's enabled datapack IDs and priority order, exact datapack bytes, relevant configs, and exact mod versions/hashes. Compare the effective loaded recipe/loot resources and registry-resolved tags before and after any proposed conversion. Preserve a snapshot and restore path. Until those facts are available, keep the manager's defaults empty and report the live audit as **unverified**.

This audit performed archive, JSON and text inspection only. It did not run a Minecraft process, local build, local test, or server mutation, and it does not replace the hosted behavioral test evidence for the new manager.
