# Redstone Link Isolator V1 — Technical Design

Design established 2026-11-06; implementation and verification updated through 2026-11-09.

**Status:** production main is implemented and available as `0.1.0` for player testing. Headless and installer evidence exists; client and full release acceptance are incomplete. This document describes the intended architecture and guarantees. The [acceptance record](../testing/redstone-link-isolator-acceptance.md) defines what has actually been tested.

The [product contract](behavior-contract.md) remains authoritative for behavior.
The [project architecture policy](project-architecture-policy.md) defines mandatory
ownership, dependency, integration, and documentation boundaries.

## 1. Approved decisions

| Decision | V1 contract |
|---|---|
| A: isolation | Same isolated SubLevel can communicate internally; world/other craft are blocked in both directions |
| Membership | Compare logical server, dimension and SubLevel UUID; never infer membership from a craft AABB |
| Controllers | Ordinary handheld is always WORLD; ordinary private control requires a lectern physically on that craft; managed controllers use their loaded smart binding target |
| Upstream behavior | Preserve Create frequency/range/power and Sable projection |
| Uncertain transitions | PENDING denies authorization; null tracking does not prove WORLD membership |
| D01 | Strong recovery of upstream-lost blocks/data and an exceptional journal are optional/deferred |
| D02 | Every train condition is a public WORLD observer; private train consumers are deferred |
| D03 | Ordinary shaped 3×3 recipe, `OBO/ELE/BPB`, output one |
| Dependency boundary | Create required; Sable + Aeronautics + Simulated activate as one optional bundle |

D01 and D02 do not remove responsibility for Fieldwork's own registry,
initialization, refresh correctness, or train source visibility/cache behavior.

### Optional integration boundary

Fieldwork always registers its own block, item, block-entity and data-component
identities. In Create-only mode those identities are inert and unobtainable;
offhand schematic assistance remains active. The complete optional bundle installs
the lifecycle runtime, server events, commands, recipes, creative exposure,
Sable-aware schematic exclusion and integration mixins.

The base and integration mixins are separate strict configurations. NeoForge
filters the integration configuration with all three `requiredMods` before Mixin
loads it. A configuration-phase payload requires client/server activation equality.
Integrated worlds receive `data/create_fieldwork_integration_required`. If the
bundle is later absent, Fieldwork logs a prominent backup/data-loss warning but
honors the player's decision to continue. Stable Fieldwork registry identities
remain decodable and inert; data owned by absent optional mods is outside
Fieldwork's recovery guarantee.

## 2. Supported scope

Included:

- Create Redstone Link transmitter/receiver blocks.
- Handheld Linked Controller and Lectern Controller standard-network input.
- Directional and Modulating Linked Receivers in the pinned Aeronautics bundled/Simulated artifact.
- Train-schedule Redstone Link global conditions through a separate D02 adapter.
- One isolator feature family with ordinary and smart blocks/BEs, position-set
  handling for multiple isolators, assembly/disassembly/split,
  load/unload/restart, and ordinary block mutations.
- Bounded client-side offhand schematic comparison, outlines and native-preview
  masking. These hints are never server ownership or authorization inputs.
- Protocol-compatible endpoints with correct location/liveness and audited source semantics; this is not blanket support for arbitrary custom wireless implementations.

Excluded:

- Vanilla redstone, Redstone Contacts, Flight Control direct proxies, seats and unrelated controls.
- ComputerCraft/other wireless systems, gateways, frequency lists, and unmanaged
  or ad-hoc controller boundary exceptions. The server-owned smart-isolator
  binding route defined in section 6 is explicitly supported.
- General Sable block/BE transfer repair, whole-batch rollback, disk/OS power-loss recovery and the deferred D01 journal.
- Private train-consumer membership, carriage cross-scope ownership, offline carrier provenance and anchor-UUID recovery.

### D02: public WORLD observer

`RedstoneLinkCondition.tickCompletion(Level,Train,CompoundTag)` calls a global `hasAnyLoadedPower(Couple)` query. Upstream does not use the Train argument, receiver distance or pair hooks, and caches through `LastChecked`/`globalPowerVersion`. It requires its own adapter.

All train conditions observe same-frequency public WORLD sources across loaded dimensions without range checks. This is an intentional consumer contract, not a fallback after failed ownership resolution. A train aboard a craft still cannot read that craft's private network.

| Confirmed WORLD positive | Potentially visible unresolved source | High | Low/inverted |
|---|---|---|---|
| Yes | Either | Complete | Wait |
| No | Yes | Wait | Wait |
| No | No | Wait | Complete |

PRIVATE sources are invisible. PENDING must not become false and accidentally complete Low. Only this condition/call site is adapted; other global callers retain upstream behavior.

`SourcePublications` tracks loaded transmitter positions through native
registration. A known different frequency or verified PRIVATE scope excludes
a pending transmitter. Unknown frequency remains potentially relevant.
`TrainConditionQuery` checks these positions even when the frequency bucket
is empty and continues searching other dimensions for a confirmed WORLD
positive. Registration, unload and stale-position removal update visibility.

A server-owned source-visibility epoch and session stamp invalidate cache on scope-only changes and pending begin/expansion/release. PENDING does not commit a new checked version; a new server session invalidates old stamps. Unregistered-source load windows and last-member removal require independent tests. No Train/Carriage membership index is part of V1.

Each condition call isolates its prepared result from nested checks, including
cache hits. A missing or mismatched result during a global power read defers
both HIGH and LOW and clears `LastChecked` for a fresh evaluation.

## 3. Scope invariants

“Same craft” means one instance identified by dimension + SubLevel UUID within one logical server, not a name, object reference or reusable plot coordinate.

| Sender/receiver | Policy |
|---|---|
| WORLD ↔ WORLD | Preserve upstream result |
| Same PRIVATE craft | Allow scope; upstream frequency/range must still pass |
| PRIVATE ↔ WORLD | Deny |
| PRIVATE A ↔ PRIVATE B | Deny |
| Any PENDING/unavailable source | Temporarily deny |

- A craft with zero verified isolators is WORLD; one or more is PRIVATE.
- A known SubLevel not fully reconstructed is PENDING, never an unverified WORLD.
- A transitioning craft's endpoints resolve PENDING individually, without
  disabling WORLD traffic for other positions.
- Pair queries read snapshots and perform ownership/map lookups only: no block scan, registry repair or ACTIVE update.
- Invalid private provenance never falls back to WORLD. Zero-isolator compatibility is not an excuse to introduce general upstream wireless fixes.

## 4. Server-owned state

Production Java is under `src/main/java/dev/tassis/createfieldwork/`:

```text
MinecraftServer instance
└─ FieldworkServerState
   ├─ VerifiedMembership      CraftKey → verified membership claim (sole scope authority)
   ├─ BindingAuthority        brass BE device→grant index; block-driven re-index
   ├─ ControllerSources       server provenance and published entry scope
   ├─ PlayerSessions          player UUID/session → validated controller input provenance and lifecycle
   ├─ WirelessRefresh         dirty dimension/frequency work and update frames
   └─ SourcePublications      pending transmitter positions and known frequencies
```

| Component | Responsibility |
|---|---|
| `platform/FieldworkServerState`, `FieldworkStateAccess`, `mixin/platform/MinecraftServerMixin` | Server-instance holder, thread checks, cleanup |
| `isolator/state/CraftKey`, `MarkerPosition`, `VerifiedMembership` | Craft identity and the verified-membership cache — the sole scope authority (membership design §§3–6) |
| `wireless/scope/Scope`, `PairPolicy`, `ScopeResolver` | WORLD/PRIVATE/PENDING and pure ownership/provenance policy |
| `wireless/train/TrainConditionQuery`, `wireless/publication/SourcePublications` | D02 visibility, epoch/session and publication windows |
| `isolator/lifecycle/IsolationRuntime`, `VisualUpdates` | Cold-path marker scan and invalidation seam, derived ACTIVE visuals |
| `wireless/refresh/WirelessRefresh`, `CreateReceiverRefreshPass`, `SimulatedReceiverRefreshPass` | Scoped recomputation, cleanup and update frames (bounded 8-pass drain) |
| `controller/routing/ControllerSources` and package-private validation/index/reconciliation collaborators | Server input provenance, endpoint indexes and retained refresh obligations |
| `controller/session/PlayerSessions` | Server-generated player session identity and transition handling |
| `isolator/ordinary`, `isolator/smart`, `isolator/binding` | Actual blocks/BEs, smart binding authority and derived visuals |
| `platform/registry/FieldworkContent` | Block, item, BE type and creative entry registration |

All mutations run on the server thread; queries use immutable snapshots. Avoid long-lived strong references to SubLevels/players: store CraftKey, UUID and server-generated session identity. Endpoint metadata is a server-owned handle. Nested source contexts are restored with `try/finally`, not prototype static state/WeakHashMaps.

Logout, dimension changes, level unload and server stop clean the relevant state. A new login with the same UUID cannot inherit an old entry. Context mismatch never silently grants WORLD. Clients do not own an authoritative registry. Failure to resolve the pinned stack's logical-server context must be diagnosed/rejected rather than silently allowed.

## 5. Membership reconstruction

The verified-membership cache (membership design §§3–6) is the sole authority.
Entry states are ABSENT / UNVERIFIED / WORLD / PRIVATE; there is no
INITIALIZING/READY/FAILED_CLOSED vocabulary and no separately persisted
count/private flag.

```text
(first query / observer add / marker change) → UNVERIFIED
UNVERIFIED ──scan sees a marker (any coverage)──────────────→ PRIVATE(positions)
UNVERIFIED ──scan, no marker, FULL coverage + one-tick guard→ WORLD
UNVERIFIED ──scan, coverage/guard unmet─────────────────────→ UNVERIFIED (PENDING; backoff retry)
WORLD ──revalidation finds incomplete coverage, no marker───→ UNVERIFIED (fail closed)
observer remove / orphan backstop ─────────────────────────→ ABSENT (PENDING; entry dropped)
```

- Rebuild from isolator **block identity** (`IsolationRuntime.markers`), not
  instantiated BEs or saved ACTIVE flags. Packed BE tags may exist before BE
  instances.
- Placement/replacement/break/explosion fire vanilla callbacks that invalidate the
  claim to UNVERIFIED; the post-tick scan re-derives the set. Do not wait for an
  arbitrary BE tick.
- `0↔1` changes scope and refreshes. Non-boundary changes maintain
  set/visual consistency without changing privacy.
- Unload/destroy tears the entry down through the observer without exposing
  still-live stale endpoints as WORLD.
- Restart reconstructs saved block facts lazily: the first query materializes a
  scan entry and answers PENDING until the scan resolves.
- A scope lookup for an unseen craft queues its dimension/UUID once; the post-tick
  loop resolves it only while the craft is still live in its container. Removed
  UUIDs cannot nominate the next occupant of a reused plot. Missing lookups do
  not create entries.

## 6. Controllers and membership

### Fixed endpoints

Use the network's server Level and `Sable.HELPER.getContaining(level,storedPos)`. Valid craft resolve through the registry; genuinely ordinary-world endpoints resolve WORLD. A null owner during an unpublished plot/load window is not proof of ordinary-world membership; initialization/publication gates must cover it.

If the container itself is unavailable, neither a plot coordinate nor a
seemingly ordinary coordinate can be classified. Both return PENDING. The
same applies to a missing endpoint position or an external source that
lost its frequency while still registered in a bucket. An unlocated live
positive source defers a train condition unless another source confirms
public power. A missing schedule level or context defers both HIGH and LOW.

### Provenance and distance are separate

Both upstream controller paths use the **player's world BlockPos**. Preserve `getLocation()` and its range quantization:

- Ordinary handheld scope is always WORLD, even while its player stands on an
  isolated craft. Player membership is not private authorization.
- Ordinary lectern scope follows the validated source block, even if its operator
  stands in WORLD. A lectern physically on PRIVATE(A) is the ordinary route to A.
- Managed hand or lectern scope follows only its loaded smart binding target;
  player and lectern craft do not retarget it.
- Distance still uses upstream player coordinates and Sable projection of the other endpoints.
- Capture provenance after upstream held-item/active-user validation. Frequencies come from the server ItemStack; no client-reported craft UUID protocol is added.
- Attach metadata before `addToNetwork`. Refresh it on frequency-entry reuse/heartbeat and device changes, not only construction.

### Session and event reconciliation

Controller authority comes from server-validated item or lectern provenance and,
for managed devices, the loaded smart binding target. Player position or craft
membership never grants ordinary handheld private authorization. `PlayerSessions`
tracks validated controller-input sessions so disconnect, dimension change,
inventory/program changes, and replacement sessions revoke or reconcile only the
affected endpoints. Production does not hook vanilla movement acceptance or use
movement proposals as controller authority; historical movement-hook findings
remain research evidence only.

Inventory/program, lectern-user, binding, lifecycle, logout/session replacement
and dimension-travel events reconcile affected endpoints. Ordinary movement and
same-dimension teleport/ack schedule no Fieldwork controller work; the next native
controller packet observes the current server position. A fixed 200-server-tick
complete safety sweep is a backstop; no extra all-controller Fieldwork pass runs
every Create tick. Preserve upstream release and 30-tick timeout and do not impose
managed item/program rules on ordinary WORLD timeout behavior. Create's native TTL
loop is unchanged.

Controller events refresh only their own changed networks. The server post-tick
drain consumes retained refresh work. A receiver exception after a committed
player or lectern change leaves that physical refresh queued; no other player's
inventory notification performs the retry. A failed pre-transfer or pre-grant
withdrawal still interrupts the operation. Registration rollback applies only
to manual entries carrying controller provenance. Create and third-party
endpoints retain their own registration failure semantics.

## 7. Narrow integration boundaries

Keep full descriptors, strict match counts and `required=true/defaultRequire=1`. Reaudit on dependency upgrades. The [mixin audit](../testing/main-mixin-audit.md) records actual production injection details.

| Target | Design |
|---|---|
| Create `updateNetworkOf(LevelAccessor,IRedstoneLinkable)V`, both `withinRange(...)Z` calls | Reject unlocated server pairs before projection. For located pairs call the original operation once, then AND scope policy; preserve Sable redirect |
| Simulated `updateSignal()V`, first `getTransmittedStrength()I` call | Denied source becomes 0; preserve direction/modulation/range |
| Train `tickCompletion(...)Z` and its single global-power call | Coordinate visibility, cache and PENDING only for that consumer |
| Controller `handleItem` → `receivePressed` | Keep upstream call; capture validated server source context |
| Controller reuse/events | Reconcile exact affected position, published scope and validity; low-frequency complete safety sweep only |
| Sable addition/removal (`SubLevelObserver`) | Invalidate or drop membership. Empty bounds require a loaded holder before WORLD publication. Sable owns allocation failure recovery. |

Create cleans dead entries; Simulated's direct loop does not. Restricted/PENDING sources therefore need liveness checks to prevent dead cached endpoints being reauthorized after plot reuse. WORLD/WORLD preserves upstream behavior. Arbitrary third-party endpoints that falsely report `isAlive=true` are outside this guarantee.

Do not replace the network handler, add a competing ordinary Redirect, target decorated private Sable handler names, intercept `Level#getSignal` or introduce gateway exceptions.

## 8. Lifecycle and publication

The eager 8-step transition protocol (tokens, overlays, barriers, candidate
views, one-shot permits, quarantine) is removed. Lifecycle is now event-driven:
Sable owns the physical operation, Fieldwork observes it through public seams and
re-derives verified membership on the post-tick loop. The
[verified-membership model](verified-membership.md) §§4–6 is the current
lifecycle/publication authority; this section retains only the durable timing
facts and the removal postcondition.

An observer sees addition before full content restoration and removal before UUID
deletion. A per-block `afterMove` precedes source clearing and cannot prove a
batch completed. Enumerate blocks only on cold paths (the post-tick scan), never
in a scope query.

Container removal preserves the old craft footprint and publishes only after the
active container no longer contains the UUID. A detached craft's marker blocks are
represented by Sable's serialized/holding data, so live plot block state is not a
stable postcondition. Incomplete removal or exceptions remain fail-closed
(PENDING). This does not claim recovery of already-lost serialized content under
D01.

Normal changes at T re-derive membership and refresh receivers on the post-tick
loop; the settle is event-driven with a cadence backstop rather than a fixed T+1
deadline (N6 soft). Native receiver registration can follow the write. A moved
receiver can retain a previously legal value through that window. New signals
and control use current authorization. Refresh runs Create before Simulated.

The membership drain logs recoverable publication failures and retries the
affected batch with capped backoff. Its keys answer PENDING during backoff.
The retry re-evaluates current authorization. Already-observed mechanical
effects can persist and a thrown write leaves output unconfirmed.

## 9. Scoped wireless refresh

- Stable pair queries never enumerate endpoints. Enumeration belongs to lifecycle/scope/controller transitions.
- Use endpoint snapshots and frequency buckets in affected server levels, covering old/new sides and receivers outside the craft. Remove dead entries safely outside live iteration.
- Use audited upstream update adapters, including LinkBehaviour `newPosition`/callback semantics; do not reinvent aggregation or spread one receiver's result to another.
- Refresh Simulated direct consumers after Create in the same pass.
- Merge dirty work, iterate snapshots and bound reentry. Failure to stabilize keeps the affected claim fail-closed and logs output status, without freezing unrelated craft.

Immutable `RefreshScope` selections use dimension → frequency set or
all-in-that-dimension fallback. Collect old keys **before touch**, add
destination/final keys and retain the union through repair, including related
controller old dimensions. Unknown load/publication frequencies expand only
involved dimensions. During withdrawal an endpoint with no position keeps
its registered bucket in the selection. If a selected external listener can
no longer supply a key, withdraw its signal directly. Asking Create to update
that listener as an anchor would create a network under a null key.

Ordinary callbacks cannot bypass the pair policy; nested requests merge into subsequent synchronous passes (8-pass bound). Controller device/lectern/lifecycle events target indexed endpoints; ordinary movement and same-dimension teleport/ack schedule no Fieldwork controller work. Pure WORLD position notifications retain Create's existing semantics.

A marker mutation invalidates the claim to UNVERIFIED and re-derives it on the post-tick scan; first/last marker changes still refresh receivers through the bounded drain. Do not overwrite nested failures.

Simulated has no permanent frequency reverse index here: selected-dimension position indexes are still linearly filtered. Same-frequency dense networks may approach receivers × endpoints work. Counters demonstrate reduced updater calls, not an MSPT improvement percentage. See [scoped-refresh evidence](../testing/scoped-refresh.md).

Stable-private controller position updates use per-frequency receiver filters. Only
four matching old/new actual/published PRIVATE(A) observations, unchanged
structural source/session/lectern identity/key/level and alive input qualify.
Other transitions use unrestricted old/new networks even at unchanged positions.
Filter union distinguishes absent keys, ALL and NONE, and reentrant unrestricted
work widens later synchronous passes. Invocation filtering never grants source
visibility or skips discovery/cleanup. Sources and native range/strength remain
upstream; see [controller movement evidence](../testing/controller-movement-refresh.md).

## 10. Failure responsibility and D01

Fieldwork is responsible for missing membership entries, reconstruction gaps, duplicate callbacks, stale private contributions, an incomplete reconstruction published as WORLD, and failed A contaminating unrelated B.

Cold-scan, coverage and refresh failures are Fieldwork/integration failures. Keep
the affected claim fail-closed (PENDING) and log diagnostics. **Only** after a
trustworthy reconstruction and authoritative block-state inspection proves actual
absence does D01's physical upstream-loss boundary apply. Normal return, an empty
BE set or a failed scan is not proof of physical loss.

D01 defers restoring blocks/data already lost by upstream and preserving the
former intent of nonexistent isolators across crashes:

- Runtime uncertainty/reconstruction failure remains affected-only PENDING, with
  diagnostics and possibly unconfirmed output.
- A complete trustworthy reconstruction follows actual surviving blocks; if all
  isolators physically disappeared, zero means WORLD.
- Unrelated success cannot release a fail-closed claim. A trustworthy
  reconstruction/teardown may release it; timers never grant WORLD.
- Do not invent phantom markers from ACTIVE/history, auto-rollback general
  transfer, or persist normal membership state.
- The lost-marker restart control remains expected-unsafe evidence outside the
  deferred stronger guarantee.

A future exceptional journal needs a separate design and interruption/I/O tests.
Test JSON or `SavedData.setDirty` alone is not durability.

## 11. Block and player content

- ID: `create_fieldwork:redstone_link_isolator`; block + BE, no GUI, frequency setting or redstone output.
- ACTIVE is derived: false in the ordinary world; true for a valid registered marker in a ready isolated craft. Normalize on load/disassembly; never use it as registry authority.
- Ordinary-world placement does not create a craft registry or periodic scan.
- Use original or legally reusable resources, not unlicensed assets copied from dependency JARs.
- English/Traditional Chinese names/tooltips, loot, item model and creative entry are implemented. State train WORLD-only behavior clearly.

Tooltip intent: aboard an assembled craft, standard links communicate only within that craft, retaining frequency/range limits; ordinary redstone and other wireless systems are unaffected.

**D03:** ordinary shaped 3×3, `OBO/ELE/BPB`, output one. Exact ingredients,
unlock behavior, smart upgrade and rationale are maintained in the
[recipe contract](2026-11-06-isolator-recipe.md). Real client crafting remains
part of player acceptance.

## 12. Client schematic assistance

- Assistance activates only for the selected offhand schematic when no valid
  main-hand schematic takes precedence. Main-hand Create behavior remains native.
  Call Create's hand selection once. A file-bearing schematic selected by
  Create without `SCHEMATIC_BOUNDS` cannot initialize its tools. Treat that
  stack as unavailable until its bounds arrive. Preserve valid selections
  and results owned by another handler. Supply slot 40 only when no usable
  selection remains and the main hand has no valid schematic. Track the
  selected slot and deployment separately so switching between same-name
  schematics cannot send stale changes to the new slot.
- Comparison reuses Create's loaded template and native transform. It does not
  parse a second schematic, place a virtual structure or force-load chunks.
- Wrong block type and a bounded set of construction-state differences are hints.
  Unsupported properties, block-entity data, expected air, unloaded positions and
  uncertain/excluded craft regions remain neutral.
- Loaded craft metadata may suppress hints near reserved/projected regions, but it
  never supplies server ownership or authorization.
- Correctly placed ordinary ghost blocks may be masked through the native preview.
  Stale, ambiguous, unsupported or over-budget state restores the ghost.
- Tick work, cache size, outlines, masks and captured craft metadata are bounded.
  No FPS or MSPT improvement is claimed.

Exact limits, comparison properties and player checks are maintained in the
[schematic evidence record](../testing/schematic-client-v02.md).

## 13. Verification boundaries

The production implementation has reached player-test delivery; client/GUI,
multiplayer and complete visual acceptance remain incomplete. Current phase
counts, artifact hashes and installer observations live only in the
[production acceptance record](../testing/redstone-link-isolator-acceptance.md).

Verification layers:

1. JUnit loads main only and checks pure policy/state; research auto-shutdown drivers must not enter unit tests.
2. `src/tools/acceptance/` uses the real main registry/isolators. Its
   fault/counter fixtures do not supply authorization answers. Research
   scope/controller/lifecycle mixins are excluded.
3. Exported transformations establish Sable/main composition; dynamic assertions establish actual behavior.
4. Installer smoke uses the packaged JAR, not ModDev class output. A future driver JAR needs an explicit acceptance profile, not a bypass of ordinary smoke's foreign-JAR rejection.
5. Record exact hashes, input/output, saves and close; clients separately verify visuals, translation, ACTIVE and actual input flow.

Required scenarios include world/same-craft/two-craft traffic, both controller
paths, rotation/range, legal7/forbidden15, marker0↔1/multiple markers, ordinary
events, multi-chunk/packed startup, real JVM restart, zero Fieldwork work for
ordinary movement and same-dimension teleport/ack, next-packet position/range
observation, withdrawal on dimension travel/session replacement,
unrelated-failure isolation and excluded-system regression.

D02 independently requires high/low, PRIVATE-only, PENDING-only, WORLD+PENDING, cross-dimension/no-range, scope-only and server-session cache invalidation, root expansion, last-member removal and late publication. Old private-train research is not acceptance of the fixed-WORLD adapter.

## 14. References and version boundary

Pinned: Minecraft 1.21.1, NeoForge 21.1.257, Create 6.0.10, Sable 2.0.5, Aeronautics bundled/Simulated 1.3.2, Java 21. Observed Mixin 0.8.7 / MixinExtras 0.5.5 are part of the composition baseline; do not add duplicate runtimes or upgrade implicitly.

- [Exact artifact audit](../research/2026-11-06-dependency-audit.md)
- [Lifecycle audit](../research/2026-11-06-lifecycle-boundaries.md)
- [Controller endpoints](../research/2026-11-06-controller-endpoints.md)
- [Movement/recovery](../research/2026-11-06-movement-and-recovery.md)
- [Probe history](../testing/scope-hook-probe.md)
- [Production acceptance](../testing/redstone-link-isolator-acceptance.md)
