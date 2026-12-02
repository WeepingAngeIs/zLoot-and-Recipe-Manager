# Interrupted selective-source recovery

## Scope prepared for hosted execution

This follow-up targets an uncovered case in the unchanged beta.2 JAR: recovery
of a non-empty prior rule set after an abrupt server-process interruption during
a reviewed restoration. Graceful restart, normal reconnect, rollback to the
original state, both overlapping-reload orders and public stack precedence
already have green evidence and are not rerun.

The only execution environment is a standard free GitHub-hosted Linux runner,
with Minecraft 1.21.1, NeoForge 21.1.249 and Java 21. The isolated branch remains
`codex/loot-recipe-manager-20261130`. All inputs are the already-published
original compatibility fixture. No current/private server data is used.

## Actual user-facing sequence

1. A native addon client connects over TCP to a separate dedicated server,
   opens the operator editor and previews/applies disabling only
   `loot_recipe_manager_compat:selected / pools/0/entries/0`.
2. Actual loot generation must retain the same-pool emerald and the diamond
   from an unrelated table. The original fixture recipe and vanilla
   iron-ingot-to-nuggets recipe must still assemble on both server and client.
3. The client previews and applies restoring that entry. A test-only reload
   preparation listener holds the real reload after production persistence
   writes the prepared journal and candidate rules, before commit.
4. The fixture inspects the real journal and non-empty backup, captures the
   native screen, then intentionally halts only this disposable JVM with exit
   code 73. The hold expires after 25 seconds and fails the test if the intended
   interruption has not occurred. No rule, journal or backup is fabricated.
5. The coordinator checks the untouched prepared transaction after process
   exit. A new server JVM starts against the same disposable fixture directory.
   Production startup recovery must restore byte-identical prior disabled
   rules, remove the journal and record its actual startup-recovery audit.
6. A new client JVM must show the recovered disable, same-pool sibling,
   unaffected other source and recipe. A fresh preview/apply restoration must
   then succeed, returning actual loot to the original baseline.

The interrupted screen may remain a preview or show pending while vanilla
reload work is held. Its actual view mode is recorded, and success is forbidden
before the deliberate stop. The connection-loss capture records the real
native disconnected screen. These are actual server responses and native mouse
actions, with no injected view or direct client/server test bridge.

## Evidence contract

The workflow `Interrupted selective-source recovery` runs only for
`[recovery-only]` pushes or an authorized explicit dispatch. Existing
passing workflows skip that marker. It rebuilds the candidate only to require
byte identity with the green archive:

- `Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.2.jar`
- 99,765 bytes
- SHA-256 `1508f0b67ad5239c0de6ff87b58c79e77ec633171d1349730ca23df72c15b37d`

One named artifact, `loot-recipe-manager-recovery-evidence-RUN-attempt-ATTEMPT`,
contains the exact candidate, twelve planned original PNGs, sanitized fixture
reports, logs, input hashes and all earlier green evidence copied unchanged
from [run 46848893416](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/46848893416).
Every capture carries its tested commit, run, process and exact archive identity.
The intentionally interrupted first server has a partial report; only the
complete restarted phase may claim a recovery pass. The collector independently
checks this distinction, the exact exit, post-halt storage, audit, restored
rules, unaffected resources and fresh restoration.

Headless unit/GameTest results retain their logs/results and have no screenshot.
Prior visual demos keep their actual separate runs and scopes. Only allowlisted
synthetic reports, fixture inputs, logs and original captures are exported;
world/player files and raw audit files are excluded.

## Limits

This establishes behavior at one real prepared-transaction interruption
boundary. It does not simulate physical power loss, disk failure or every crash
boundary. Actual loot comparisons use 64 documented mixed seeds and are not
probability estimates. The public fixture does not establish complete/private
Unyielding parity, internet authentication or proxy compatibility.

This document describes the prepared check. A pass requires a completed hosted
run and inspection of its original artifact.
