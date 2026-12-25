# S0 Verified-Membership Empirical Facts — 2026-12-24

Test-only empirical probe evidence for the lazy [verified-membership
model](../design/verified-membership.md) §10 stage S0, recorded 2026-12-24. The
model is now implemented and the eager registry has since been removed (R1);
this document preserves the S0 facts as observed then, when the probe ran
against production main and **read** the then-eager registry (never writing it).
It answers the questions S0 was authorized to fix: assembly/load synchronicity,
silent mutation paths, explosion/holding/move event coverage, coverage
semantics, and the `SubLevelObserver.tick` seam. Conclusions here fed the §11
parameter resolutions; they are facts, not design changes.

## Run context

- Command: `./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=s0`
  (~35 s; the phase resets its world each run).
- Final run artifacts: `run-fieldwork-acceptance/s0-facts.json`
  (63 events, dumped 2026-12-24T08:59:38Z) and `result-s0.json`
  (14/14 assertions passed: six probe-mechanism checks plus the suite's
  standing registry-invariant checks). `run-fieldwork-acceptance/` is scratch
  and is overwritten by every run; this document is the durable record.
- Six successful independent runs produced identical event sequences for the
  shared stages (08:26Z run: 47 events; 08:37Z run: 56 events; the final
  08:59Z run added the craft2 plot-transfer events and one assertion). Craft
  UUIDs differ per run (random); every position, count and ordering was
  deterministic.
- Pinned stack per AGENTS.md (MC 1.21.1 / NeoForge 21.1.257 / Create 6.0.10 /
  Sable 2.0.5 / Aeronautics 1.3.2). The inspected Sable jar's SHA-256
  (`c8710f85…7e7ab`) was confirmed equal to the `smoke/artifacts.lock` pin on
  2026-12-24, satisfying the §2.3 re-confirmation caveat.

## Methodology

- **Stage tags prove synchronous execution.** Every event is tagged with the
  driver stage active at log time. An event under a stage tag occurred inside
  that stage's call. Events that occur during server ticks *between* staged
  calls inherit the previous stage's tag — that inheritance is itself the
  signature of Sable's queued processing and is how the async explosion
  aftermath (F5) was identified.
- **`sableStack`** records whether Sable frames were on the stack when a
  callback fired (true = Sable-internal traffic; false = probe/vanilla path).
- **Level attribution.** Plot blocks live in the host (overworld) level's chunk
  system at far-away plot-space coordinates, routed through Sable plot holders
  inside `ServerChunkCache`. Events record `Level` identity hashes; hashes are
  per-JVM, so identity matching is within-run only.
- **Stage schedule** (server ticks): 21 = world-setup, assemble, inship-place,
  inship-break, explode (all in one call); 23 = unload; 25 = load;
  27 = move-unload; 29 = move-observe; 31 = move-load; 33 = coverage-setup;
  35 = coverage-unforce; 37 = coverage-observe; 41 = coverage-restore;
  43 = coverage-reobserve; 45 = finish + teardown.
- The probe never writes the production registry. `registrySnapshot` reads
  `FieldworkStateAccess.get(server).registry().snapshot(key)`;
  `markers(...)` reads `IsolationRuntime.markers(ServerSubLevel)`.

## Facts

### F1 — Level identity and plot hosting

`craft.getLevel()` is the same overworld `ServerLevel` the probe holds
(within-run identity-hash match; class `ServerLevel`; dimension
`minecraft:overworld`). The plot is a `ServerLevelPlot`; its
`getLoadedChunks()` holders wrap overworld `LevelChunk`s at plot-space chunk
positions. All observed block traffic — probe writes, Sable transfer writes,
and vanilla callbacks — lands in the overworld level.

### F2 — `assembleBlocks` is synchronous

`SubLevelAssemblyHelper.assembleBlocks` fired `SubLevelObserver.onSubLevelAdded`
inside the call (`sableStack=true`), and on return the plot existed with a
center block and one loaded chunk column (two-block floor). No deferred
materialization was observed at assembly.

### F3 — In-ship placement via `moveBlocks` is synchronous and double-fires

The transfer completed before the next probe statement, in this order:
materialize the marker at plot coordinates (`setBlockState` false→true,
`moved=true`), remove the source in the overworld (`moved=true` + vanilla
`IsolatorBlock.onRemove`), then re-place at plot coordinates (`setBlockState`
true→true + `onRemove`/`onPlace` pair). The plot scan immediately afterwards
found the marker and the eager registry was READY at that position — the
"s0 marker visible by plot scan immediately after move" assertion.

### F4 — Direct in-ship writes fire vanilla callbacks

`level.setBlock` at plot coordinates fired the same double-fire pattern
(false→true, then true→true + `onRemove`/`onPlace` pair) with
`sableStack=false`; the registry included the new position within the same
call. `level.removeBlock` fired `setBlockState` true→false + `onRemove`; the
registry shrank immediately. Player-style place/break inside a plot needs no
Sable-side hook.

### F5 — In-ship explosion: synchronous survival, event-covered async aftermath

A power-3.0f `DESTROY` explosion (`explode()` + `finalizeExplosion(true)`) at
`center.east(3)` left both isolators intact synchronously (blast resistance
1200); the registry and sublevel count were unchanged at the explode-after
checkpoint. During the following server ticks, Sable's queued processing
(heatmap split) ran: it added a child sublevel (`onSubLevelAdded`,
`sableStack=true`), wrote a block with `moved=true`, and removed the east
marker via a `moved=true` write that fired vanilla `onRemove` — the registry
shrank to the center marker by the next checkpoint. **Every aftermath mutation
was event-covered** (observer add + vanilla block callbacks); no silent
mutation was observed.

### F6 — Unload/holding/reload round-trip

`moveToUnloaded` fired `onSubLevelRemoved(UNLOADED)` synchronously
(`sableStack=true`), removed the entry from the container, and created a
holding entry retaining the last physics pose (`Pose3d{position=(320.9
119.644 0.5), …}`, `relations=[]`). Because the destination chunk was
force-loaded, Sable's queued processing **auto-reloaded within ~1 tick**:
`onSubLevelAdded`, same UUID, same center, holding map cleared. The later
manual `loadHoldingSubLevel` was a no-op (entry already consumed); markers were
immediately visible by plot scan after reload. A holding entry whose
destination chunk is *not* loaded stays held — queries then see an absent
sublevel, which is the fail-closed PENDING path.

### F7 — Move round-trip preserves identity

`moveToUnloaded` to a different destination chunk (`[23, 0]`) plus auto-reload
yielded the same UUID, the same center, intact markers and a READY registry.
No relocation occurred — the holding round-trip does not move a craft. True
same-UUID relocation runs through the physics teleport path and was **not
exercised** (see gaps); it is covered by the existing controller-movement
acceptance, not by S0.

### F8 — `SubLevelObserver.tick` fires every server tick

24 calls from registration (tick 21) to finish (tick 45); call sites
`SubLevelContainer.lambda$tick$0` → `SubLevelContainer.tick` →
`ServerSubLevelContainer.tick`. The cadence-revalidation backstop can ride this
seam or the existing `ServerTickEvent.Post` loop.

### F9 — Coverage semantics (second craft)

A second craft at overworld origin `(400, 120, 0)` with a 24-block floor
spanning chunks (25,0)+(26,0), both force-loaded before assembly:

- The plot reported **three** loaded chunk columns at plot-space positions
  (`n=3 chunks=[[1280064, 1280320], [1280065, 1280320], [1280066, 1280320]]`)
  — the loaded set includes margin beyond the floor footprint. At the
  assembly checkpoint the marker had not yet transferred, so the plot scan
  reported `markers=[]` and the eager registry resolved `READY positions=[]`
  (WORLD) — confirming the empty-plot resolution path: a full-coverage scan of
  a genuinely marker-less plot legitimately asserts WORLD, exactly as R1's
  coverage gate would allow.
- `moveBlocks` then transferred the marker into the 3-column plot with the
  same synchronous double-fire pattern as F3 (plot-side `moved=true` write,
  overworld removal with vanilla `onRemove`, plot-side re-place with
  `onRemove`/`onPlace`; all `sableStack=true`, inside the coverage-setup
  call): `coverage-after-move` reported `markers=[center2]` and registry
  `READY positions=[center2]`. **Marker visibility in a multi-chunk plot scan
  is confirmed**, not extrapolated from a single-column plot.
- Dropping the external forced flag on chunk (26,0) (no players present) did
  **not** unload it within 8 server ticks (`hasChunk(26,0)=true` at ticks 37
  and 43) and did not change the plot's reported loaded chunks, container
  membership, marker visibility or registry state. **External force
  manipulation did not produce a partially loaded plot**; plot chunk residency
  is governed by Sable's own load tickets.

### F10 — The eager production registry stayed correct throughout

At every checkpoint — assembly, in-ship place/break, synchronous explosion
result, async split aftermath, unload, holding reload, move round-trip,
coverage stages, teardown — the production registry was READY with correct
positions. The event surfaces observed here (vanilla block callbacks,
`SubLevelObserver` add/remove/tick) are sufficient to maintain correct
membership state, which is the lazy model's seam set.

### F11 — Teardown is clean and event-covered

`removeSubLevel(REMOVED)` + `processSubLevelRemovals` fired
`onSubLevelRemoved(REMOVED)` per sublevel (`sableStack=true`); all three
sublevels (main craft, split child, second craft) were removed without error.

### F12 — Reproducibility

All six successful runs' shared-stage event sequences were identical (the
final run only added the craft2 plot-transfer events and one assertion on
top). No flaky ordering, missing callback, or count drift was observed.

## Parameter implications (§11)

| §11 item | S0 outcome |
|---|---|
| 2 — cadence M | **M=200 stays.** No uncovered silent mutation path was found: every observed mutation, including Sable's own `moved=true` writes during transfers and split aftermath, fired vanilla `IsolatorBlock.onPlace/onRemove` and/or `SubLevelObserver` events. Per the pre-approved "event-coverable" branch, M remains a large backstop. |
| 2 — materialization guard | **Relax two ticks → one tick.** Assembly, in-ship placement and holding reload all materialized markers synchronously within the triggering call (F2–F4, F6); the only delayed path (explosion aftermath) is destructive and event-covered (F5). The one-tick guard stays as cheap asymmetric-risk insurance for unobserved paths such as cold reconstruction at restart. |
| 3 — `MarkerMutationMixin` | **Isolator role retired outright.** Vanilla callbacks covered all observed mutations (F3–F5). The D02 transmitter-indexing role is unaffected and out of S0 scope. |
| §4 R1 coverage rule | `getPlot().getLoadedChunks()` (plot-space `ChunkPos` via holder `getChunk().getPos()`) is the runtime coverage source, with observed margin beyond the floor footprint (F9). No externally inducible partial coverage; Sable-driven structural change (split) arrives with events (F5). `getBoundingBox` exists in the pinned jar but was not captured at runtime — implementation must pair the two. |
| §5 cadence seam | Confirmed: `SubLevelObserver.tick` every server tick (F8) plus the existing post-tick loop. |

**Operational note.** A holding round-trip fires observer UNLOADED + re-ADD
(F6–F7), so the lazy model briefly re-verifies (a tick-scale PENDING window)
on every unload/reload cycle. N6 is soft and the owner approved few-tick
windows on 2026-12-24; the eager model's T+1 settle had the same UX footprint.

## Gaps and not exercised

1. **True same-UUID relocation** (physics `teleport` path). The holding
   round-trip preserves UUID/center; relocation is covered by the
   controller-movement acceptance phases, not S0.
2. **Cold reconstruction at server restart** (the lazy first-query path). To be
   pinned by S1/S2 shadow parity against the existing seed/reload phases.
3. **Direct external unforce of plot-space chunks** — deliberately not attempted:
   those chunks are live block storage governed by Sable's force-load tickets;
   unforcing them risks corrupting a running plot and losing the evidence dump.
4. **Heatmap-split internals** are Sable-internal; only the external effects
   (observer add, `moved=true` writes with vanilla callbacks) are recorded.
5. **D02 transmitter-indexing** path — out of S0 scope.

## Reproduction

```sh
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=s0
```

Read `run-fieldwork-acceptance/s0-facts.json` (event list, per-event stage
tags) and `result-s0.json` (assertions) after the run; both are scratch and are
overwritten by the next run. Probe source:
`src/tools/acceptance/java/dev/tassis/createfieldwork/acceptance/S0ProbeAcceptance.java`
(staged driver) and `S0Probe.java` (fact collector); trace mixins:
`S0TraceMixin.java`, `S0ChunkTraceMixin.java` (phase-gated on
`fieldwork.acceptance.phase=s0`, `remap=false`, absent from shipping JARs).