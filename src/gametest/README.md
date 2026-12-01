# Hosted integration scenario

This source set belongs only to the disposable GitHub Actions GameTest run. Its
`loot_recipe_manager_test` mod, item, recipes, loot tables, tag, modifier, and
structure are excluded from the normal test JAR delivered to the user.

`ManagerGameTests.actualLootRecipesPermissionsAndRollback` runs one asynchronous,
sequential scenario so resource reloads cannot race between independent tests.
It verifies:

- Real modded-item loot generation before and after disabling one table entry.
- The same item remains available from an unrelated source and a nested table.
- Related entries in the same pool remain visible, and continue producing loot.
- Expanded tags resolve an optional missing member without losing real members.
- A false loot condition remains false throughout edits and rollback.
- A pre-existing, scoped `neoforge:add_table` global modifier still runs.
- Item name/registry ID searches and same-pool navigation use the server API.
- Opaque dynamic entries and conditional odds are labelled conservatively.
- A batch with an invalid rule makes no partial change.
- Ordinary-player requests, stale previews, and revoked operator permission are rejected.
- Ordinary reload retains the complete rules and their actual effects.
- Rollback restores original recipes and actual loot behavior.
- A relative-weight change from 3 to 1 appears in the real loaded loot table and
  reduces the target's output in the declared deterministic seed sample.
- Real crafting matches and assembled recipe outputs disappear and return with
  the selected recipe toggle; a `neoforge:false` recipe never becomes craftable.
- Test actors' inventories remain unchanged.

The sample uses indices 1 through 128 mapped to 64-bit seeds by the SplitMix64
mixing sequence in `sampleSeed`; the result JSON records the exact formula.
Adjacent small random seeds can correlate the first choice of a single-roll
table, so they are not used as a coverage sample. Resolved tag membership is
asserted separately from actual generation of both tag items. This tests
deterministic behavior, not an estimated exact probability. Expected
deterministic outcomes (disabled source, sole eligible item, and preserved
modifier) are asserted directly as well.

The fixture adds a required mixin to `GameTestServer.waitUntilNextTick`, enabled
only by the `gameTestServer` run property. Vanilla's queued-task drain remains
intact; a monotonic 50 ms pacing interval caps the server at 20 ticks per second.
The 2400-tick scenario timeout therefore has its normal 120-second wall-time
scale instead of expiring in roughly one second while reload futures are still
pending. No gameplay assertion or timeout count is relaxed. The result JSON
records whether pacing was enabled, observed paced waits, and elapsed wall time.
The pacing code and mixin are excluded from the production archive.

FakePlayer requests exercise server handlers and permission enforcement. A new
FakePlayer with the same profile verifies a fresh authoritative view after
reload. This is **not a real network reconnect test**, a client rendering test,
or a full Cobblemon Unyielding integration test. No mod-specific quest engine is
installed in this fixture.

The normal loot API is used rather than `getRandomItemsRaw`, so global modifiers
are included. Crafting is verified through `RecipeManager.getRecipesFor` and
`assemble`, in addition to direct recipe-ID presence checks.
