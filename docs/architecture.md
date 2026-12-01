# Integration and review notes

`ResourceScanMixin` intercepts the static `SimpleJsonResourceReloadListener.scanDirectory` return for `recipe`, `loot_table` and discovery-only `loot_modifiers`. An instance-prepare hook would miss the reloadable loot-registry route.

`RuntimeHooks` stages deep-copied effective JSON by resource-manager identity and freezes the rule set for each generation. Captures are published only when a complete recipe/loot generation is available. The server-wide rule file loads in mod construction before the first datapack scan.

`RuleEngine` validates an entire batch before transforming copied JSON. Source hashes and stable direct-entry paths prevent silent retargeting. The original table indices, conditions and functions are preserved.

`ManagerService` owns permission checks, revisions, player-bound expiring previews and transactions. It validates before persistence, journals the previous rules, reloads through Minecraft's normal resource pipeline, checks the actual loaded managers, prepares the new catalog, then commits. Packet delivery is best-effort after the persistence boundary and cannot cause an in-memory-only rollback. Server-session guards prevent callbacks from modifying a later integrated world. Pending UI notifications are deferred so an immediate final error cannot be overwritten by an older pending view.

Recipe decoding can skip malformed entries without failing the whole reload. Loot validation also has warning paths. Therefore a successful reload future alone is not a verification result. Disabled recipes are checked in the actual recipe manager; edited tables are decoded/encoded and compared with actual loaded tables. Only loader-generated pool names absent from the source are normalized away. Both the old and new target sets are checked for source drift, including restored recipes that no longer have an active override.

`RuleStore` requires atomic rename, journals incomplete transactions, retains bounded backups/exports and rejects path traversal/symlinked state. A committed journal's candidate must still exist and match its hash before recovery cleanup. Admin audit identity includes a player's UUID where available.

The production mod has no dependency on Cobblemon, Simply Swords, quest mods or an additional configuration/UI library. Those mods' ordinary registered items and captured resources are discovered where supported; opaque mechanisms are explicitly incomplete.

## Primary API references used in source review

NeoForge 1.21.1 branch inspected at commit `2ffbdab6d4ef41bce895fbeb14cca0795af239f0`:

- [RecipeManager conditional decoding](https://github.com/NeoForged/NeoForge/blob/2ffbdab6d4ef41bce895fbeb14cca0795af239f0/patches/net/minecraft/world/item/crafting/RecipeManager.java.patch)
- [MinecraftServer reload integration](https://github.com/NeoForged/NeoForge/blob/2ffbdab6d4ef41bce895fbeb14cca0795af239f0/patches/net/minecraft/server/MinecraftServer.java.patch)
- [PlayerList recipe/tag synchronization](https://github.com/NeoForged/NeoForge/blob/2ffbdab6d4ef41bce895fbeb14cca0795af239f0/patches/net/minecraft/server/players/PlayerList.java.patch)
- [Datapack sync event](https://github.com/NeoForged/NeoForge/blob/2ffbdab6d4ef41bce895fbeb14cca0795af239f0/src/main/java/net/neoforged/neoforge/event/OnDatapackSyncEvent.java)
- [LootTable freezing and modifier route](https://github.com/NeoForged/NeoForge/blob/2ffbdab6d4ef41bce895fbeb14cca0795af239f0/patches/net/minecraft/world/level/storage/loot/LootTable.java.patch)
- [Global loot modifier resource ordering](https://github.com/NeoForged/NeoForge/blob/2ffbdab6d4ef41bce895fbeb14cca0795af239f0/src/main/java/net/neoforged/neoforge/common/loot/LootModifierManager.java)
- [Official 1.21.1 payload documentation](https://github.com/NeoForged/Documentation/blob/main/versioned_docs/version-1.21.1/networking/payload.md)
- [Official 1.21.1 GameTest documentation](https://github.com/NeoForged/Documentation/blob/main/versioned_docs/version-1.21.1/misc/gametest.md)

These references support API choices, not a claim that this source has compiled. The exact pinned NeoForge 21.1.249 build remains the hosted compilation target.
