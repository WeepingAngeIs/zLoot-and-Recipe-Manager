# Loot and Recipe Manager

A permission-checked Minecraft **1.21.1 NeoForge** editor for discoverable recipe and loot sources, prepared for Cobblemon Unyielding. The initial overrides are empty. Existing datapacks, configs, player items and progression are preserved.

**UI checkpoint: beta.3 passed compact native verification in [run 46946564969](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46946564969).** The bounded translucent panel leaves 36% of the compact game view outside its backing. Native backup selection, reviewed rollback, actual restored loot/crafting, unchanged inventory and Close passed. The [consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46946564969/artifacts/15642932323) contains the exact JAR, nine new original compact captures and seven reused normal-size captures/ordinary-reload results for the identical JAR. The normal parent run's later fixture failure remains explicitly recorded. The original delayed push triggered successfully; no additional run was requested when harvesting it. [Exact candidate, original evidence, trigger audit and scope](docs/world-visible-editor.md).

**Native gameplay application also passed on the identical beta.3 in [run 46991214012](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46991214012).** Actual Survival crafting consumed the selected recipe's ingredient before disabling, produced and consumed nothing while disabled, and worked again after reviewed rollback. The unrelated vanilla recipe remained craftable in all three states; only normal crafting changed inventory. The [consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46991214012/artifacts/15664762622) adds nine original crafting captures and retains the complete accepted panel evidence unchanged. [Exact result, original captures and limits](docs/native-crafting.md).

**Native fresh chest opening passed on that same exact beta.3 in [run 47006972673](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47006972673).** Six initially unresolved chests were opened through the real client's rendered target and normal use key. With matched seed 42, fresh selected chests yielded three diamonds before disable, three emeralds while disabled, and three diamonds after rollback; each fresh control still yielded one diamond. Previously opened contents and empty player inventory were retained. The [consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47006972673/artifacts/15672866817) adds nine original chest/world captures and reuses the complete accepted crafting/panel bundle unchanged. [Exact package, first-open proof, original evidence and limits](docs/native-chests.md).

**Verified regression baseline: beta.2 passed the hosted regression and dedicated lifecycle checks.** [Dedicated run 46838468944](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46838468944) verified reconnect, full server/client process restart, the optional client channel, rollback and both concurrent reload orders. Its [consolidated evidence artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46838468944/artifacts/15584140788) includes the exact test JAR, 16 new original dedicated captures and unchanged matching regression evidence from [run 46837443554](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46837443554): 34 unit tests, 149 actual-server assertions and 27 separately scoped native captures. Complete live Unyielding compatibility remains unverified. See [verification status, exact hashes and coverage gaps](docs/verification-status.md).

The later [public stack-precedence run 46848893416](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46848893416) also passed with the identical beta.2 JAR. Its [consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46848893416/artifacts/15588545403) adds fifteen original in-game captures for five effective recipe/loot stack states after safe reload and reuses the earlier green evidence unchanged. See [the original public fixture inputs, method and observed results](docs/stack-precedence.md); this is not private/full-pack Unyielding parity.

[Interrupted recovery run 46934111275](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46934111275) passed with that same JAR. After a real client requested restoring one disabled source, the disposable server halted abruptly during its prepared transaction. A fresh server/client recovered the exact prior disable while preserving the sibling entry, other source and two unrelated recipes; a new reviewed restoration then succeeded. The [latest consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46934111275/artifacts/15635679130) adds twelve original native captures and retains all earlier green evidence unchanged. See [the result, method and limits](docs/interrupted-recovery.md). Existing passing checks were not rerun.

**The saved selective override also survived a normal dedicated restart on exact beta.3 in [run 47020436328](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47020436328).** The same disposable save reopened with identical rule bytes, the fresh client displayed the restriction, and two previously unopened chests produced three emeralds/no diamonds for the disabled source and one diamond for the unaffected control. Original resources, loaded recipe IDs and empty inventory stayed unchanged. The [consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47020436328/artifacts/15679330942) adds five originals and reuses the accepted chest/crafting/panel evidence. The disposable second client used NeoForge's documented early-window-off workaround after an earlier bootstrap failure; default early-window startup is outside this pass. [Exact package, save continuity, originals and limitation](docs/chest-restart.md).

**One supported nested-reference edit passed on exact beta.3 in [run 47031865430](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47031865430).** Native search, item/source navigation, Preview and Apply disabled only the existing parent reference. A matching fresh chest changed from three diamonds to empty; the independent control still contained one diamond. The shared child table, unrelated recipes, earlier chest contents and empty inventory stayed unchanged. The [consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47031865430/artifacts/15684455520) adds eight originals and retains the accepted restart/chest/crafting/panel evidence. No restart/persistence or earlier matrix was repeated. [Exact scope, original captures and input provenance](docs/nested-chests.md).

**Restoring that disabled nested reference also passed on the identical beta.3 in [run 47035380719](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47035380719).** Native Preview restore original and Apply removed the one parent override. The next unopened selected chest returned to all 27 recorded baseline slots (three diamonds), while the fresh unrelated control still contained one diamond and the loaded shared child stayed unchanged. The [consolidated artifact](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/47035380719/artifacts/15684673448) adds six original captures and reuses the accepted nested baseline/disable evidence unchanged. Only its approved synthetic rule was recreated before first launch; no old save, disable matrix or persistence test was repeated. [Exact package, native restore result and scope](docs/nested-restore.md).

## Intended use

The same JAR belongs on the server and on administrators' clients that need the screen. Other NeoForge players can join without the manager client JAR; that optional-channel behavior passed a real dedicated-server connection test. Server rules remain active, and the admin command explains how to obtain the optional client screen. This is a test candidate, not a verified complete Unyielding deployment.

Open `/lootmanager` as an operator with permission level 2 or higher. `/lootmanager status` also works from the console. Every server request, preview and final apply rechecks permission; the client cannot grant itself editing rights.

1. Search by item name, namespace, or registry ID.
2. Select an item and filter its discoverable sources by recipe, chest loot, entity loot, other loot, or modifier resource.
3. Open a source. “See related entries in same pool” lists the other entries competing for that pool's selection.
4. Preview a recipe disable, direct source-entry disable, relative-weight change, or restoration of the original resource behavior.
5. Review scope, original source pack/hash, before/after entries, related weights, shared child-table callers, odds assumptions and progression warnings.
6. Apply the reviewed change. The server saves a backup, reloads, verifies the loaded result and reports success only after persistence commits. Failed verification restores the previous rules and reloads again.

The Apply control follows the complete preview body. A partially clipped action button is inactive. Previews expire after five minutes and cannot be applied after the server revision changes or by a different player.

An edit is rejected before persistence changes if another resource reload is active. External reloads are rejected while an edit is applying, verifying, committing or rolling back. Retry after the first operation completes; no delayed reload is silently queued. This prevents overlapping resource generations from leaving saved rules different from actual loaded loot or recipes.

## Supported scope and limits

| Source | Discovery | Editing |
| --- | --- | --- |
| Captured recipe JSON | Loaded recipe results plus directly declared results | Disable exact recipe ID; restore this manager's override |
| Direct `minecraft:item` pool entry | Item ID and same-pool siblings | Disable or set weight 0–1,000,000 |
| Direct `minecraft:tag` pool entry | Loaded, merged runtime members; optional missing items naturally excluded | Whole tag-entry disable/weight only; no per-member exclusion |
| Direct `minecraft:loot_table` reference | Recursive discovery with cycle/depth bounds; child table navigation | Whole reference disable/weight; editing a shared child affects all callers |
| Direct `minecraft:empty` entry | Empty outcome and siblings | Disable/weight |
| Compound/alternative/sequence/custom/dynamic entries | Supported descendants may be discovered; opaque outputs may be absent | Read-only in this beta |
| Conditional resources | Original conditions preserved; loaded/inactive state shown where known | Supported loaded source entries only; no forcing false conditions true |
| Global loot modifier JSON | Resources mentioning the item can be listed | Read-only; resource presence does not prove activation or order |
| Programmatic recipes, scripts, trades, pity, quest/raid rewards | Incomplete or unavailable | Unsupported/read-only; no claim of complete acquisition coverage |

Disabling an entry sets **both weight and quality to zero** so positive luck cannot revive it. A plain weight-zero override preserves original quality and can therefore behave differently under luck. Functions, conditions and entry indices are retained. Whole-entry changes do not modify a shared item tag globally.

Granular removal is supported for a directly listed weapon in a selected table/pool/entry. If a weapon comes from an expanded tag or a shared child table, this version clearly exposes the broader edit scope. It does not pretend that a whole-tag edit removes only the searched weapon. Per-item tag exclusions and safely cloned nested paths are useful next adapters.

“Restore original” removes this manager's override. It does not enable a recipe another datapack disabled, or replace externally configured loot behavior.

### Probability language

A relative weight is not a percent. For simple direct-item/empty pools, the editor can show the entry-selection ratio `w / sum(w)` under vanilla selection semantics. Conditions and quality turn this into a conditional weight share under explicit eligibility/luck assumptions. Tags, nested/compound entries and unsupported weight sums produce unknown odds.

For a restricted fixed-roll pool, `1 - (1 - p)^n` describes at least one selection of that one entry across independent pool rolls. It does not silently aggregate all entries for the item, all pools in a container, external callers, functions or opaque hooks. Final delivered-item and whole-container odds remain unknown where unsupported. No simulated estimates are presented as exact probabilities.

## Storage, scope and rollback

Rules are stored in `config/loot_recipe_manager/`:

- `rules.json`: versioned manager overrides, initially absent/empty.
- `backups/<uuid>.json`: previous complete rule snapshots.
- `pending.json`: transaction journal; unfinished work is recovered on process startup.
- `audit.jsonl`: timestamped admin identity, operation summary and state hashes, with bounded rotation.
- `exports/`: inert JSON rule exports and captured source audits.

**Scope is the server installation, not one world.** Dedicated instances normally have one server configuration. Integrated worlds opened from the same client instance share these rules. They are initialized before datapack loading to avoid a startup window where configured removals are missing.

Rules pin the canonical JSON SHA-256 of the whole source resource. A changed/missing source fails validation instead of silently retargeting an entry after pool order changes. Backups are likewise revalidated before restoration. If packs have changed, reconcile a copy of the rule set against the new sources; do not delete backups or guess new fingerprints.

Writes use a forced temporary file and atomic rename. Unsupported atomic replacement fails the edit. A prepared transaction journal restores the previous snapshot at process startup; a committed journal is cleaned up only after the saved candidate hash is verified. Disk failure or unverified rollback locks editing and reports the problem. A storage recovery fault requires restarting the complete client/server process after addressing its cause.

Changes affect future loot generation and current recipe availability. Already-generated chest contents, inventories, quest eligibility and advancements are not changed. No action grants items.

Exports contain selected pack IDs, effective captured JSON, source pack IDs, canonical hashes and manager overrides. Canonical JSON hashes are distinct from original archive/raw-byte hashes. Export alone changes no rules. This beta exports inert JSON, not an automatically installed datapack; there is no unreviewed import path.

## Unyielding audit

See [the source audit](docs/unyielding-rule-audit.md) and [its provenance manifest](docs/unyielding-rule-provenance.json).

The latest accessible complete snapshot is **Cobblemon Unyielding 1.0.15**, whose manifest identifies NeoForge **21.1.249**. Its match to the current live server is unverified. It includes Waxweaver in two custom loot tags, whereas a historical CU-Balance archive removes it. Both Waxweaver and Wickpiercer appear in packaged quest requirements. The historical restricted-recipe archive has Charm of Life II disabled but does not contain the two requested Ars restrictions.

Those findings are evidence for preserving the current resources and showing warnings. They are not imported as presets. No existing JAR or datapack is recommended for immediate removal. Simply Swords pity, Apotheosis affix/rarity behavior, quest engines, brewing-specific mechanics, armor balancing and Raid Den IV settings remain separate without verified adapters.

## Hosted verification

The only permitted build/test runner for this project is the free standard GitHub-hosted `ubuntu-latest` runner in this public repository. The prepared workflow has read-only repository permissions and no release, publish, deployment or installation job.

It compiles on Java 21 against NeoForge 21.1.249 and checks:

- JUnit resource-transform, hash-drift, duplicate-rule, validation, persistence, crash-recovery, backup and export tests.
- One sequential GameTest scenario exercising actual modded-item loot and crafting, source-specific disable, weight 3→1, preserved unrelated/nested/tagged/conditional sources and an existing global loot modifier, recipe toggles, reload/rollback, permission denial/revocation, stale previews and unchanged inventories.
- Xvfb client rendering fixtures at actual 320×240 and 640×360 GUI resolutions, including scrolling, search, weight input, read-only controls and long previews. These use fixture server views and do not claim a multiplayer connection test.
- A separate in-game evidence run in a fresh disposable integrated world, showing real server responses for important editor scenarios. Original scenes use a direct server test bridge. Three labelled scenarios exercise real client payloads and gracefully disconnect/rejoin that same newly generated world, verifying persisted source/recipe restrictions, unchanged inventory and synchronized recipe restoration after rollback. This does not claim remote multiplayer or fresh-client-process coverage.
- A separate [dedicated compatibility fixture](docs/dedicated-compatibility.md) connects rendered clients to a dedicated server over loopback TCP, uses native controls and actual payloads, verifies normal reconnect, restarts both server and client JVMs, connects a NeoForge client without this addon, and settles both controlled concurrent reload orders against actual loot, crafting and saved rules. It uses original disposable fixture resources and no private current server data.

One artifact named `loot-recipe-manager-evidence-<run_id>-attempt-<run_attempt>` contains original screenshots, per-scenario scope and source/run metadata, reports/logs and candidate JAR hashes. The Minecraft checks launch the packaged production JAR alongside separate fixture archives. Each runtime checks the loaded archive, class origins and original class-resource bytes; the collector matches the production SHA-256 and byte count to the delivered JAR. Accepted visual stages can be reused only for the identical production JAR and retain their original run, commit and fixture. A passing identity check alone is not a passing test. Headless checks explicitly have no screenshots, and synthetic layout demos are separate from actual in-game views. See [the evidence policy](docs/evidence-policy.md). Fixture mods, items and test resources are excluded from the deliverable JAR.

The dedicated workflow consolidates its new results and original captures with the unchanged matching green regression bundle in `loot-recipe-manager-dedicated-evidence-<run_id>-attempt-<run_attempt>`. It retains the earlier failed beta.1 reproduction in a labelled diagnostic subset, never as proof of beta.2 passing behavior.

Pending gaps include compatibility against the complete exact Unyielding mod set, internet latency, online authentication, proxies and clients without NeoForge. Graceful process restart passed; crash recovery is covered by the persistence unit tests. Existing feature boundaries and the small recipe rollback-summary copy issue are recorded in the verification document.

No local build/test, live or TEST installation, paid runner, default-branch merge or release is part of this work.
