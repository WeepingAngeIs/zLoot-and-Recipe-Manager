# Public effective recipe and loot stack fixture

This is a narrow follow-up to the green beta.2 dedicated run
[46838468944](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46838468944).
It compares original public fixture datapacks in a real dedicated server and
connected rendered client on Minecraft 1.21.1 / NeoForge 21.1.249 / Java 21.
It does not contain or claim parity with private/current Unyielding packs.

Production source is unchanged. Before launching Minecraft, the hosted runner
requires the candidate to match the previous green beta.2 archive exactly:
99,765 bytes, SHA-256
`1508f0b67ad5239c0de6ff87b58c79e77ec633171d1349730ca23df72c15b37d`.
No previous unit, GameTest, layout, integrated-world, reconnect, restart,
permission or concurrent-reload scenario is rerun by this workflow.

## Inputs and expected comparisons

The fourteen JSON/pack metadata files under `ci/fixtures/stack-precedence/`
are original fixture data using vanilla items and this repository's existing
compatibility namespace. They extend the already-public recipe, weighted loot,
nested-reference and conditional examples. They contain no user pack bytes,
player data, copied third-party assets or historical Unyielding rule presets.
The hosted input manifest records every source path, raw SHA-256 and byte count.

| State | Fixture priority, low to high | Recipe | Selected loot | Item tag |
| --- | --- | --- | --- | --- |
| Upper wins | lower, upper | Echo shard produces two emeralds | Diamond weight 1, emerald weight 3; three rolls | Lower diamond/iron plus upper emerald; optional missing item omitted |
| Unchanged reload | lower, upper | Identical to the first state | Identical effective bytes and deterministic actual outputs | Identical resolved members |
| Reversed priority | upper, lower | Echo shard produces one diamond | Diamond weight 3, emerald weight 1 | Same three members, with reversed source order recorded |
| Conditional top | lower, upper, conditional | False load condition; no fallback to the lower recipe | Pool condition is always false; direct and nested generation yield nothing | `replace:true` leaves gold ingot only |
| Restored original stack | lower, upper | Identical to the first state | Identical effective bytes and actual outputs | Original merged members restored |

The nested table and expanded-tag table come from the lower pack throughout.
The unrelated original compatibility table is never replaced. These checks
separate a resource's winning definition from tag merging and from runtime
conditions. The intended loader semantics are documented by NeoForge's
[resources](https://docs.neoforged.net/docs/1.21.1/resources/),
[tags](https://docs.neoforged.net/docs/1.21.1/resources/server/tags/) and
[load conditions](https://docs.neoforged.net/docs/1.21.1/resources/server/conditions/)
documentation; assertions must still pass in the exact hosted target.

## Actual behavior and safe reload

Pack order changes call the native `MinecraftServer.reloadResources` path.
The unchanged-stack case invokes the ordinary `/reload` command. Each operation
must finish successfully, with exactly one native generation and an unlocked
editor, before the next stage starts. This fixture does not repeat the already
passing overlapping-reload cases or modify the production reload guard.

At each stage the server compares selected pack order, all contributing
resource layer hashes, winning raw bytes, canonical original JSON, manager
catalog provenance, loaded loot codec, actual recipe lookup/assembly and actual
loot generation. It generates direct, nested, tag and unrelated loot using
64 fixed mixed seeds. Counts are deterministic behavior comparisons, not odds
estimates, and generated results are never granted to a player.

The separate client connects over loopback TCP and opens the real manager UI.
Its ordinary request/response payloads must show the winning source/hash and
current tag size. The client independently checks its synchronized recipe
manager, assembled output and item-tag registry. No screen view is injected and
no direct server service bridge is used. Both sides require unchanged synthetic
inventory hashes. The manager's rule list remains empty throughout.

## Evidence and execution limits

Only the exact authorized branch's `[stack-only]` commit or its explicitly
dispatched workflow starts this check. The existing regression and lifecycle
jobs are skipped. Standard `ubuntu-latest` Actions, a disposable world and
fixed offline synthetic profiles are used; no local game/build/test, live/TEST
access, installation, release, paid runner or private server input is involved.

One named `loot-recipe-manager-stack-evidence-RUN-attempt-ATTEMPT` artifact
contains the exact candidate, fourteen original fixture input files, per-stage
reports, logs and fifteen new original native PNGs. Each state has recipe,
loot-entry and tag-entry captures with its run, commit, process and archive
identity. The complete previous green bundle is copied without modification,
including its separately labelled older failed reproduction. Prior headless
results have no screenshot; older layout demos retain their actual scope.

This document describes the prepared check. A pass requires the artifact's
`newStackChecksPassed` flag and no validation errors. It cannot certify any
missing private/current effective pack stack, exact external mod integration,
internet latency, online authentication or proxy behavior.
