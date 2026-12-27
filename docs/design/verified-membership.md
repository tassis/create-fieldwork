# Verified Membership Model

> **Status: IMPLEMENTED — the sole scope-membership authority.** Since R1
> (2026-12-25) `ScopeResolver.craft()` answers from this cache and the eager
> transaction layer is gone: no `TransitionCoordinator` (or its capture /
> postcondition / publication collaborators), no `IsolationRegistry`, no Sable /
> Simulated lifecycle mixin wraps, and no barrier / token / overlay / permit /
> quarantine / candidate-view machinery remains in production main. The
> [behavior contract](behavior-contract.md) remains the product authority and the
> [V1 technical design](redstone-link-isolator-v1.md) remains the top-level
> technical design; this document owns the membership/scope model and supersedes
> V1 §8's lifecycle protocol. Nothing here changes the product behavior matrix,
> the scope/pair policy, invariants 1–7, or decisions D01–D03. The R2 acceptance
> matrix is green; executed evidence lives in the
> [production acceptance record](../testing/redstone-link-isolator-acceptance.md)
> and the [S0 empirical facts](../testing/s0-verified-membership-facts.md).

## 1. Summary

The registry is a **verified membership cache**, not an eagerly maintained mirror:

- Sable remains the sole structural authority for physical craft state.
- Fieldwork caches *verified* isolator-membership claims per `CraftKey`, rebuilt
  by cold-path scans of SubLevel plot chunks (`IsolationRuntime.markers`).
- Fail-closed lives in the verification layer: any unverified, incomplete or
  expired claim resolves to `PENDING` and denies.
- Change detection uses only public seams: `SubLevelObserver`, vanilla block/BE
  callbacks, and the existing `ChunkEvent` / `ServerTickEvent` wiring.
  Fieldwork does not intercept Sable allocation or removal.

The product-visible behavior is one owner-approved relaxation: membership
resolution after a transition may take a few server ticks (`PENDING` denies in
the meantime) instead of a T+1 settle deadline. No new leak path is introduced;
the single correctness-relevant residual risk (a stale WORLD claim) is bounded by
the verification rules in §4 and the cadence backstop.

## 2. Motivation and requirements

### 2.1 Requirement analysis

The isolator product requirement decomposes into:

| # | Requirement | Nature |
|---|---|---|
| N1 | Unknown membership → PENDING → deny | Hard (product safety) |
| N2 | Same-craft internal communication allowed | Hard (product) |
| N3 | Hot-path queries constant-time, no block scanning during evaluation | Hard (performance; contract) |
| N4 | Isolator placement/removal eventually reflected | Hard (latency unbounded in contract) |
| N5 | Never wrongly resolve WORLD (no leak) | Hard (= N1 applied) |
| N6 | Minimal PENDING windows / T+1 settle | **Soft — owner decision 2026-12-24: a few ticks after assembly completion are acceptable** |
| N7 | Minimize crash surface from dependency version drift | Hard (owner concern: unexpected crashes) |

Evaluation criterion set by the owner: **prefer the design whose explanation
chains are shorter and easier to trace.** Answering "why is this endpoint WORLD?"
is now "cache entry, its verification basis, and any invalidation since" — one
concept — instead of mixin → token → overlay → candidate → barrier → publication
→ refresh → registry.

### 2.2 Why the eager model was replaced

The eager model kept an authoritative registry consistent *at the instant* of
each Sable transition so observable PENDING windows stayed within T+1. That
bought N6 at the cost of four `required=true` wraps over Sable/Simulated
internals, an 8-step transition protocol with tokens/overlays/barriers/candidate
views/one-shot permits/quarantine concentrated in a 685-line coordinator (over
the [code organization policy](code-organization-policy.md) threshold), and an
allocation-failure compensation protocol whose only purpose was cleaning up
Fieldwork's own partial state. Meanwhile the failure mode that actually harms
players — upstream data loss on cold recovery — remained deferred (D01). The
complexity budget was invested in synchronous-transition rigor, not recovery, so
the eager layer was removed in favor of the bounded, event-driven cache below.

## 3. Core model

Sable owns physical state. Fieldwork owns *verified claims about isolator
membership*, derived from block identity (contract invariant 7) and never from
visual flags. Scope resolution keeps the contract's Core Model exactly:
endpoints resolve WORLD / PRIVATE / PENDING; pair policy unchanged.

Cache entry states per `CraftKey` (`VerifiedMembership.State`):

| State | `answer()` result |
|---|---|
| ABSENT | PENDING (handle gone without observer remove; orphan backstop drops it) |
| UNVERIFIED | PENDING; a scan is queued |
| WORLD | WORLD; queried claims revalidate at most once per M ticks |
| PRIVATE | PRIVATE(positions) |

The cache is never required to be a mirror. It is required to never assert WORLD
without a verified basis, and never assert PRIVATE without an observed marker.
Everything else is cache. Queries are O(1) map reads (N3); the first query for an
unseen craft materializes a scan entry (restart recovery) and answers PENDING
until the scan resolves.

**Dimension separation.** Entries, scan/revalidate/coverage queues and the
failed-refresh batch are all keyed by the full `CraftKey` (dimension + UUID), and
observer removal re-derives the key from the removed craft's own level. A
same-UUID craft in another dimension therefore can never reuse an entry, disturb
a settled claim, or be removed by a foreign observer event; a cross-dimension
query materializes independently and answers PENDING until its own scan
resolves. State lives on one logical server's `FieldworkServerState` and is
rebuilt from the container after a restart (seed/reload acceptance phases), so a
cross-server restart never reuses stale claims.

## 4. Verification rules (asymmetric risk)

The two published claims — WORLD and PRIVATE — have opposite risk profiles;
rules follow the asymmetry.

| Stale claim | Consequence | Class |
|---|---|---|
| PRIVATE while the craft actually lost its last isolator | craft stays over-isolated a few ticks | Safe (UX only) |
| WORLD while an isolator is actually present | **leak** | Dangerous (violates N1/N5) |

- **R1 (dangerous direction).** A WORLD claim is published only from a scan with
  **full coverage** *and* a **materialization guard**: the craft must have been
  observable for at least **one** full server tick (`GUARD_TICKS=1`) since the
  last materializing event. S0 (2026-12-24) observed synchronous materialization
  — assembly, in-ship placement and holding reload all complete their block
  traffic within the triggering call — so the one-tick guard is cheap
  asymmetric-risk insurance for unobserved paths (e.g. cold reconstruction at
  restart). Coverage is "every bounding-box chunk position is a loaded holder
  position" (`getPlot().getLoadedChunks()`); plot bounding boxes are content
  bounds and may exclude the center anchor by design, so **no center gate is
  applied**. A missing box fails closed to `UNDETERMINED`. Sable's
  `BoundingBox3i.EMPTY` sentinel (min > max on every axis) marks a plot that
  never registered content bounds. An interrupted allocation can expose this
  sentinel before loading any chunk. Require at least one loaded holder for
  `FULL` in this case; otherwise coverage is `UNDETERMINED`.
  While coverage or the guard is unmet, the entry stays
  `UNVERIFIED` → PENDING, with a backoff (§5) so an unconfirmable plot does not
  spin.
- **R2 (safe direction).** A PRIVATE claim publishes from *any* scan that
  observed at least one marker — presence is monotone, so partial coverage is
  sufficient and PRIVATE is never delayed. Stale PRIVATE claims are tolerated;
  they are repaired by events and the next scan.
- **Invalidation.** Event-driven first: observer remove → teardown; marker
  callback → `UNVERIFIED`. Cadence backstop: any queried WORLD claim revalidates
  at most once per **M=200** server ticks per craft (`REVALIDATE_INTERVAL`,
  matching the controller safety-sweep precedent), amortized on the post-tick
  loop. S0 found no externally inducible silent mutation path, so M stays a
  backstop. A WORLD lookup at least 200 ticks after the last successful scan
  enqueues the key once and returns the verified answer. Repeated lookups
  preserve the original queue time. The threshold determines eligibility.
  Actual completion also depends on the next query and the FIFO backlog.
  Every scan checks coverage against live plot holders. The Sable 2.0.5
  `LevelPlot` audit found holder addition during assembly and expansion and
  list clearing during whole-craft removal. It identified no independent
  plot-chunk unload operation on a live craft.
- **Refresh.** Only scope-affecting state changes (ABSENT/UNVERIFIED↔
  PRIVATE↔WORLD) enqueue `WirelessRefresh` work; receivers may retain previously
  legal cached output until the refresh lands, which the contract already allows.
  The D02 visibility epoch re-keys from entry state changes
  (`FieldworkServerState.invalidateVisibility`); existing chunk-event generations
  are retained. No-op churn (UNVERIFIED↔UNVERIFIED) keeps the PENDING answer and
  never queues.

## 5. Change-detection seams and cache re-derivation

All seams are public; there are no Sable lifecycle mixins.

| Seam | Mechanism | Covers |
|---|---|---|
| Craft add/remove | `SubLevelObserver` (`addObserver`) | assembly, disassembly, split (a split is a series of native child assemblies/removals), unload (`UNLOADED`), removal (`REMOVED`) |
| Server load | first query per craft materializes a scan entry | restart reconstruction is the normal lazy path, not an exceptional one |
| Marker identity change | vanilla `IsolatorBlock.onPlace/onRemove`, BE `onLoad` → `IsolationRuntime.markerChanged` → `VerifiedMembership.markerChanged` | player placement/break, transfer-time changes, Sable-internal `moved=true` writes |
| Chunk load/unload | `FieldworkChunkEvents` | Maintains publication, receiver and binding indexes. Whole-craft loss uses the observer above. |
| Cadence | existing `ServerTickEvent.Post` → `postTick()` loop | bounded residual for silent mutation paths; orphan/ghost reconcile backstop |

The post-tick loop (`postTick()`) drains a scan queue and a revalidate queue
under a per-tick budget (`SCAN_BUDGET_PER_TICK=16`), applies the materialization
guard and coverage gate. Normal observer removal immediately drops the entry.
For missed removal notifications, each entry becomes eligible for an owner
lookup after 6,000 membership ticks (five minutes at 20 TPS). The insertion-ordered
map doubles as a queue: check up to 16 due entries per tick and move checked
entries to the tail. Reads do not change the order. A backlog can delay a check.
This budget is separate from block scans and the 200-tick WORLD revalidation.
A missing owner invalidates the claim and queues confirmation; continued absence
for at least two ticks allows eviction. Scope queries still check live ownership
before trusting cached membership. Coverage-unconfirmable scans
back off to `COVERAGE_RETRY_INTERVAL=200` instead of re-enqueueing every tick.

When revalidation work is pending, four of the 16 slots are reserved for it.
Revalidation can also use any remaining scan slots. With no due work, all 16
slots are available for scans. Both queues snapshot only their budgeted prefix.
Marker invalidation cancels a pending cadence check and queues a fresh scan.

If binding re-indexing, affected-network selection or refresh throws a runtime
exception or linkage error, the failed batch retains its craft keys. Queries
for those keys return PENDING during backoff. Entering and leaving backoff
invalidates train visibility. Retry uses the current block and network state.
The delay starts at 10 ticks and increases by 10 per failure up to 100 ticks.
Warnings include attempt number, affected count and delay. New publications
drain separately from a due retry. Their success cannot reset a pending retry.
An output write failure leaves actual output unconfirmed.

### 5.1 Binding cache re-derivation on scope change

A scope change re-derives the binding grants of the affected crafts from blocks
before the refresh. `VerifiedMembership.drainRefresh` batches the
scope-affecting crafts and calls `BindingAuthority.reindexCrafts(crafts)`, which
re-scans each craft's loaded plot for brass isolator BEs and rebuilds the device
index once.

This is required because a Sable holding reload can re-materialize plot chunks
out of order: a brass BE's chunk event can fire before its craft re-registers, so
`currentCraft()` is still null and the entry is dropped and never re-added,
leaving a stale grant unpruned. `reindexCrafts` is the **block-driven successor
of the removed transaction `candidate()`**: membership scope changes key it,
never a transaction, and it is never called on a query path (N3). The binding
authority itself stays block-anchored — the BE stores the device→grant list and
`instance` stamp, and a craft is derived from position via `currentCraft()` — so
re-indexing from blocks is the natural compaction trigger.

## 6. Lifecycle mapping

Sable owns the physical operation; Fieldwork observes it through the seams above
and re-derives claims on the post-tick loop. There is no pre-write fence, barrier
or candidate view.

| Operation | Behavior |
|---|---|
| Load | no hook; first query → PENDING → scan → resolve |
| Assembly | observer add → `UNVERIFIED`; queries PENDING until scan; PRIVATE publishes as soon as a marker is seen |
| Move | no hook; a same-UUID holding round-trip fires observer `UNLOADED` + re-add, a tick-scale PENDING window per round-trip (N6 soft); positions repaired by the next scan |
| Disassembly | observer remove → teardown; BE `onLoad` in world re-validates markers |
| Split | unchanged; observer per native child assembly |
| Allocation/removal | Addition queues an unverified entry. Empty bounds without holders stay PENDING. Removal drops the entry. Sable owns cleanup and retry. |
| Block identity | vanilla callbacks → invalidate → PENDING → rescan |

## 7. Removed and retained

**Removed (R1, 2026-12-25):**

- `isolator/lifecycle/TransitionCoordinator` (and nested `View`/`Position`/
  `Transaction`), `TransitionCapture`, `TransitionPostconditions`,
  `TransitionPublication`.
- `isolator/state/IsolationRegistry` — `VerifiedMembership` absorbs its role
  (`answer` / `stateOf` / `indexed` / `positions`). `MarkerPosition` is a
  standalone record in `isolator/state`.
- The four Sable/Simulated lifecycle mixin wraps (`AssemblyLifecycleMixin`,
  `LoadLifecycleMixin`, `ContainerLifecycleMixin`, `DisassemblyLifecycleMixin`)
  and the `MarkerMutationMixin` isolator-fencing role.
- The 8-step protocol, tokens, overlays, `blocked()` barriers, candidate views,
  one-shot permits, withheld/quarantine ledgers, allocation compensation, and the
  `BindingInteractions` `failedTokens`/`blocked` gates.
- The S1/S2 shadow-reconcile drivers and phase-gated trace tooling (their purpose
  ended with the flip).

**Retained:**

- Create/Simulated decision-point hooks (`RedstoneLinkNetworkMixin`,
  `SimulatedReceiverMixin`, `TrainConditionMixin`, network registration /
  publication mixins): the product decision points with no public policy seam —
  the irreducible core.
- Controller/session/lectern mixins (broader vanilla targets, out of scope here).
- `WirelessRefresh` (the dirty/pending 8-pass drain survives; `View`/`Permit`/
  `Frame` are gone), the publication layer re-triggered by verification events,
  `SourcePublications` tracking for D02 pending transmitters during native
  registration, the binding layer, visuals (`VisualUpdates`, low-frequency),
  `IsolationRuntime.markers` scan, vanilla marker callbacks.

**Contract invariants re-checked:** 1–7 all hold (no scanning during evaluation;
reconstruction from block identity is the normal path; isolation still ends only
with the last isolator leaving, via a full-coverage re-scan). D01 is unchanged:
lost upstream data still reconstructs as WORLD after a trustworthy scan.

## 8. Applied contract amendments

The contract/V1 clauses that described the eager model were amended when this
model landed:

| Document / clause | Was | Now |
|---|---|---|
| behavior-contract registry requirements | "Build the initial position set atomically during assembly/load before making endpoints queryable." | Endpoints are queryable at all times; unverified membership resolves PENDING; verified sets publish from cold-path scans under §4 rules. |
| behavior-contract registry requirements | "Register and unregister isolators on placement, replacement, player break, explosion, split/reassembly, unload, disassembly, and server stop." | These observations invalidate or repair verification state; cold re-verification bounds silent paths. |
| behavior-contract container-removal clause | preserve footprint and barrier through withdrawal | Observer-driven teardown; no live-plot postcondition validation (no barrier exists to validate). |
| behavior-contract allocation-failure clause | discard partial, release barrier when postcondition holds, else quarantine | Observe addition/removal and withhold WORLD until coverage is verified. Sable owns any remaining allocation. |
| V1 §8 | 8-step transaction protocol, T+1 settle | Superseded by this document's §§4–6; the settle deadline becomes event-driven repair + cadence backstop. |

Not amended: behavior matrix, invariants, controller tier, Core Model/pair
policy, D01/D02/D03.

## 9. Residual risks

| Risk | Direction | Bound | Mitigation |
|---|---|---|---|
| Stale WORLD claim via a silent mutation path (theoretical raw chunk writes) | Dangerous | First eligible query at age ≥200 ticks plus queue latency | S0 found events for all observed mutations. Each scan checks coverage. |
| Materialization race (scan mid content-restoration) | Dangerous if unguarded | R1 guard + full coverage | S0 confirmed synchronous materialization within the triggering call on every exercised path; guard set to one tick |
| Partial plot coverage on very large ships | PENDING latency only | Coverage-gated WORLD; queue/cadence re-scans | Cadence; owner-accepted windows |
| Behavioral assumption drift (observer timing, coverage semantics, tick seam) | Silent | — | Assumptions are acceptance-testable phases instead of load-time mixin descriptors; upgrade governance (artifacts.lock + audit re-run) still applies to remaining mixins |
| Failed Sable allocation occupies a plot | Same-tick retry can fail | Deny unverified scope; leave plot ownership to Sable | No guarantee of upstream cleanup or recovery time |
| PENDING windows (a few ticks) | UX | Owner-approved 2026-12-24 | — |

## 10. Verification

- **S0 — empirical probes** fixed the parameters (M=200, one-tick guard,
  `MarkerMutationMixin` isolator-role retirement, coverage source). Findings are
  recorded in the [S0 facts](../testing/s0-verified-membership-facts.md); the
  probe source (`S0ProbeAcceptance`, `S0Probe`, `S0TraceMixin`,
  `S0ChunkTraceMixin`) is phase-gated on `fieldwork.acceptance.phase=s0` and
  excluded from shipping JARs.
- **S1/S2-A shadow parity and the S2-B query-path flip** validated the cache
  against the eager registry and then a ground-truth oracle before the flip; the
  shadow drivers were removed with R1. The journey is summarized in the
  [production acceptance record](../testing/redstone-link-isolator-acceptance.md).
- **R2 — full acceptance matrix** re-ran green after the transaction layer was
  removed, including the consecutive-JVM persistence pairs. The current phase
  counts and artifact identity live only in the
  [production acceptance record](../testing/redstone-link-isolator-acceptance.md).

## 11. Owner decisions (2026-12-24)

1. **Contract amendments approved** (§8, applied with R1).
2. **Cadence parameters:** the event-coverable branch — no silent mutation path
   found, so M=200 stays as a backstop and no invalidation-hint wrapper is
   needed; the materialization guard is one tick (synchronous materialization
   confirmed on all exercised paths).
3. **`MarkerMutationMixin`:** isolator role retired outright (vanilla callbacks
   covered every observed mutation, including Sable-internal `moved=true`
   writes). The D02 transmitter-indexing role is retained unchanged.
4. **Sable upstream wishlist** downgraded from blocking to optional.
5. **N6 is soft:** a few ticks of PENDING after assembly are acceptable.

## Appendix A: Evidence index

- Production code: `isolator/state/VerifiedMembership.java` (cache, states,
  scans, `drainRefresh`), `isolator/binding/BindingAuthority.java`
  (`reindexCrafts`, `scope`), `wireless/scope/ScopeResolver.java` (cache-only
  query path), `isolator/lifecycle/IsolationRuntime.java` (marker scan,
  invalidation seam), `platform/FieldworkServerState.java` (composition root, visibility
  epoch).
- Contract/design: behavior-contract registry/fail-closed clauses; V1 §8
  (superseded by §§4–6 here).
- Jar facts (constant-pool inspection of `sable-neoforge-1.21.1-2.0.5`,
  SHA-256 confirmed equal to `smoke/artifacts.lock`, 2026-12-24):
  `SubLevelObserver` methods, `SubLevelRemovalReason` values,
  `SubLevelContainer.addObserver`, `SableSubLevelContainerReadyEvent`, absence of
  BlockEvent/Explosion handling.
- S0 probe evidence (2026-12-24): [S0 findings](../testing/s0-verified-membership-facts.md).
- R2 acceptance evidence: [production acceptance record](../testing/redstone-link-isolator-acceptance.md).
