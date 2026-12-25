# Verified Membership Model (Proposed)

> **Status: APPROVED by owner 2026-12-24.** All five open items are resolved
> (§11). S0 (test-only probes) executed 2026-12-24 with results in the
> [S0 findings](../testing/s0-verified-membership-facts.md): no silent mutation
> path found (M=200 stays), synchronous materialization observed (guard relaxed
> to one tick), `MarkerMutationMixin` isolator role retired (§11 resolutions).
> S1 (shadow reconcile) executed 2026-12-24 with 28/28 assertions: zero
> dangerous-direction divergences across the lifecycle matrix; the safe-direction
> findings and S2 inputs are recorded in the
> [production acceptance record](../testing/redstone-link-isolator-acceptance.md)
> and §10 below. S2-A (production-cache shadow parity) executed 2026-12-24
> with 31/31 assertions: zero dangerous divergences against a ground-truth
> oracle and finding-1 resolved. S2-B (query-path flip) executed 2026-12-24:
> `ScopeResolver.craft()` answers from the cache once membership has begun,
> and the full acceptance matrix re-ran green on the flipped tree; the
> synchronous-driver settle pattern and its ordering rule are recorded in the
> [production acceptance record](../testing/redstone-link-isolator-acceptance.md).
> The eager wraps remain authoritative outside the flipped query path until S3. Until
> implementation lands, the [V1 technical design](redstone-link-isolator-v1.md)
> §8 lifecycle protocol remains the current implementation model and the
> [behavior contract](behavior-contract.md) remains the product authority.
> The contract amendments enumerated in §8 of this document apply only after
> S2/S3 implementation lands. Nothing here changes the product behavior
> matrix, the scope/pair policy, invariants 1–7, or decisions D01–D03.

## 1. Summary

Replace eager, transaction-synchronized registry maintenance (four Sable/Simulated
lifecycle mixin wraps plus the coordinator barrier/token/overlay/permit machinery)
with a **verified membership cache**:

- Sable remains the sole structural authority for physical craft state.
- The Fieldwork registry becomes a cache of *verified* isolator-membership claims,
  rebuilt by cold-path scans of SubLevel plot chunks — a mechanism already
  shipping in production (`IsolationRuntime.markers`).
- Fail-closed moves from the transaction layer to the verification layer: any
  unverified, incomplete or expired claim resolves to `PENDING` and denies.
- Change detection uses only public seams: `SubLevelObserver`, vanilla block/BE
  callbacks, `ChunkEvent`/`ServerTickEvent` wiring that already exists, and an
  optional container-ready event. **Zero Sable lifecycle mixins remain.**

The product-visible change is one owner-approved relaxation: membership
resolution after a transition may take a few server ticks (PENDING denies in the
meantime) instead of the current T+1 settle deadline. No new leak path is
introduced; the single correctness-relevant residual risk (a stale WORLD claim)
is bounded by the verification rules in §4 and the evidence plan in §10.

## 2. Motivation and owner decisions

### 2.1 Requirement analysis (2026-12-23/24 discussion)

The isolator product requirement decomposes into:

| # | Requirement | Nature |
|---|---|---|
| N1 | Unknown membership → PENDING → deny | Hard (product safety) |
| N2 | Same-craft internal communication allowed | Hard (product) |
| N3 | Hot-path queries constant-time, no block scanning during evaluation | Hard (performance; contract L254) |
| N4 | Isolator placement/removal eventually reflected | Hard (latency unbounded in contract) |
| N5 | Never wrongly resolve WORLD (no leak) | Hard (= N1 applied) |
| N6 | Minimal PENDING windows / T+1 settle | **Soft — owner decision 2026-12-24: a few ticks after assembly completion are acceptable** |
| N7 | Minimize crash surface from dependency version drift | Hard (owner concern: unexpected crashes) |

Evaluation criterion additionally set by the owner: **prefer the design whose
explanation chains are shorter and easier to trace** (concise/traceable form).

### 2.2 Why the current model pays for N6

Every Sable lifecycle wrap exists to keep an eager authoritative registry
consistent *at the instant* of each transition, so that observable PENDING
windows stay within T+1. That choice produced:

- Four `required=true` wraps over Sable/Simulated internals
  ([mixin audit](../testing/main-mixin-audit.md) rows 25–28): each is a
  load-time contract that fails loudly on signature drift but carries
  silent-semantics risk (R4) on behavioral drift.
- The 8-step transition protocol, tokens, overlays, barriers, candidate views,
  one-shot permits and quarantine states (V1 §8), concentrated in a 685-line
  `TransitionCoordinator` — the largest class in the codebase and over the
  [code organization policy](code-organization-policy.md) 400-line threshold.
- An allocation-failure compensation protocol (contract L290–294) whose only
  purpose is cleaning up Fieldwork's own partial state during a wrapped
  allocation.

Meanwhile the failure mode that actually harms players — upstream data loss on
cold recovery — remains deferred (D01), with expected-unsafe controls
(seed5/reload7) documented in probe history. The complexity budget is invested
in synchronous-transition rigor, not in recovery.

### 2.3 Decisive feasibility facts (verified 2026-12-23/24)

| Fact | Evidence |
|---|---|
| Cold-path scan already ships, via public Sable API | `IsolationRuntime.markers(ServerSubLevel)` enumerates `getPlot().getLoadedChunks()` → sections → marker filter (IsolationRuntime.java:57–72); `TransitionPublication.reconstruct` already consumes it (TransitionPublication.java:47–60) |
| Query path is already lazy-shaped | `ScopeResolver`: `getContaining` null + `inBounds` → PENDING (ScopeResolver.java:22–23); INITIALIZING → PENDING + O(1) `missing(key)` enqueue (ScopeResolver.java:37–39; TransitionCoordinator.java:129–133) |
| Post-tick reconcile loop already ships | `FieldworkChunkEvents.tick(ServerTickEvent.Post)` → `retryPending()` (FieldworkChunkEvents.java:25–27; TransitionCoordinator.java:554–565); `ChunkEvent.Load/Unload` wiring with generation ordering already exists |
| Vanilla callbacks cover transfer-time marker changes | `IsolatorBlock.onPlace/onRemove` + BE `onLoad` → `IsolationRuntime.markerChanged` (IsolatorBlock.java:39–48; IsolatorBlockEntity.java:13–15); code comments confirm these fire during transfers |
| Public observer API exists | `SubLevelContainer.addObserver`; `SubLevelObserver.onSubLevelAdded/onSubLevelRemoved(SubLevel, SubLevelRemovalReason{UNLOADED, REMOVED})` and a `tick(SubLevelContainer)` method (audited jar, constant-pool inspection) |
| Observer timing already documented | "An observer sees addition before full content restoration and removal before UUID deletion" (V1 §8, L225) |
| Sable contains no BlockEvent/Explosion handling | jar inspection: no `BlockEvent`/`Explosion` references outside render/particle/client paths |
| Empty-plot fail-safe already exists | `inBounds(pos) → PENDING` absorbs failed/partial allocations without Fieldwork-side rollback |

Provenance: jar inspection used a locally installed `sable-neoforge-1.21.1-2.0.5`
copy; its SHA-256 was confirmed equal to the `smoke/artifacts.lock` pin on
2026-12-24, so the inspected artifact is the pinned one. Timing facts above
are additionally pinned by the existing bytecode audit; S0 re-pinned the
assembly/load/observer timing facts on 2026-12-24
([findings](../testing/s0-verified-membership-facts.md)).

## 3. Core model

Sable owns physical state. Fieldwork owns *verified claims about isolator
membership*, derived from block identity (contract invariant 7, L284) and never
from visual flags. Scope resolution keeps the contract's Core Model exactly
(L184–250): endpoints resolve WORLD / PRIVATE / PENDING; pair policy unchanged.

Registry entry states per `CraftKey`:

| State | Query result | Current analogue |
|---|---|---|
| ABSENT | PENDING + enqueue verification | missing-lookup queue (L151–154) |
| UNVERIFIED | PENDING; verification scheduled | INITIALIZING / FAILED_CLOSED / quarantine |
| PRIVATE(positions) | PRIVATE | READY(non-empty) |
| WORLD(basis) | WORLD; rate-limited revalidation | READY(empty) |

The registry is never required to be a mirror. It is required to never assert
WORLD without a verified basis, and never assert PRIVATE without an observed
marker. Everything else is cache.

## 4. Verification rules (asymmetric risk)

The two READY claims have opposite risk profiles; rules follow the asymmetry.

| Stale claim | Consequence | Class |
|---|---|---|
| PRIVATE while the craft actually lost its last isolator | craft stays over-isolated a few ticks | Safe (UX only) |
| WORLD while an isolator is actually present | **leak** | Dangerous (violates N1/N5) |

- **R1 (dangerous direction).** A WORLD claim is published only from a scan
  with **full coverage** (every chunk position intersecting the SubLevel's
  global bounds reported loaded by its plot; plots with non-confirmable
  coverage — e.g. partial load, expansion semantics — count as partial) **and**
  a **materialization guard**: the craft must have been observable for at least
  **one** full server tick since the last materializing event (observer add,
  load, plot-bounds change). S0 (2026-12-24) observed synchronous
  materialization — assembly, in-ship placement and holding reload all
  complete their block traffic within the triggering call — so the original
  two-tick span straddling the documented "addition precedes content
  restoration" timing (V1 L225) is no longer needed for exercised paths; the
  one-tick guard stays as cheap asymmetric-risk insurance for unobserved paths
  (e.g. cold reconstruction at restart). S0 also confirmed
  `getPlot().getLoadedChunks()` as the runtime coverage source (plot-space
  positions with margin beyond the footprint) and found no externally
  inducible partial-coverage state. While coverage or the guard is unmet, the
  entry stays UNVERIFIED → PENDING.
- **R2 (safe direction).** A PRIVATE claim publishes from *any* scan that
  observed at least one marker — presence is monotone, so partial coverage is
  sufficient and PRIVATE is never delayed. Stale PRIVATE claims are tolerated;
  they are repaired by events and the next scan.
- **Invalidation.** Event-driven first: observer remove → teardown; marker
  callback → UNVERIFIED; plot chunk unload → WORLD claim's coverage basis is
  lost → UNVERIFIED. Cadence backstop: any WORLD claim that is queried
  revalidates at most once per M server ticks per craft (M=200 default,
  matching the existing controller safety-sweep precedent, V1 §6; **confirmed
  by S0 2026-12-24** — no uncovered silent mutation path was found, so M
  stays as a backstop per §11.2), amortized on the existing post-tick loop. Query cost stays O(1) (N3):
  revalidation is a queue append, exactly like today's `missing(key)`.
- **Refresh.** Only scope-affecting state changes (ABSENT/UNVERIFIED↔
  PRIVATE↔WORLD) enqueue `WirelessRefresh` work; receivers may retain
  previously legal cached output until the refresh lands, which the contract
  already allows (V1 L246: "Only previously legal cache may linger"). The D02
  visibility epoch re-keys from transaction begin/end to entry state changes;
  existing chunk-event generations are retained.

## 5. Change-detection seams (all public; zero new mixins)

| Seam | Mechanism | Covers |
|---|---|---|
| Craft add/remove | `SubLevelObserver` (public `addObserver`) | assembly, disassembly, split (per contract L300 a split is a series of native child assemblies/removals), unload (`UNLOADED`), removal (`REMOVED`) — all S0-confirmed, including the async split child's add and clean teardown |
| Server load | first query per craft + optional `SableSubLevelContainerReadyEvent` warm-up | restart reconstruction becomes the normal lazy path, not an exceptional one |
| Marker identity change | vanilla `IsolatorBlock.onPlace/onRemove`, BE `onLoad` → existing `markerChanged` (logic change: invalidate to UNVERIFIED instead of requiring READY) | player placement/break, transfer-time changes |
| Chunk load/unload | existing `FieldworkChunkEvents` wiring | coverage-basis loss for WORLD claims; re-scan scheduling for partially loaded plots |
| Cadence | existing `ServerTickEvent.Post` → reconcile loop | bounded residual for silent mutation paths |
| Plot move (same UUID) | S0: a holding round-trip fires observer `UNLOADED` + re-ADD with same UUID/center/markers — event-covered, with a tick-scale PENDING window per round-trip (N6 soft); true physics relocation was not exercised in S0 and is covered by controller-movement acceptance. Analysis stands: a move relocates markers *with* the craft, so a non-empty claim stays true (scope unaffected); positions are repaired by the next scan | safe-direction staleness only |

S0 (2026-12-24) closed the in-ship-explosion case: the async heatmap-split
aftermath fires an observer add and its `moved=true` writes fire vanilla
callbacks — event-covered ([findings](../testing/s0-verified-membership-facts.md)).
Raw chunk access remains a theoretical residual bounded by R1 cadence; no
production path uses it.

## 6. Lifecycle mapping (replaces V1 §8 operation table)

| V1 §8 operation | Eager model today | Verified membership model |
|---|---|---|
| Load (`fullyLoad` wrap) | pre-load fence + INITIALIZING | no hook; first query → PENDING → scan → resolve; optional ready-event warm-up |
| Assembly (`assembleBlocks` wrap) | barrier + ledger + candidate | observer add → UNVERIFIED; queries PENDING until scan; PRIVATE publishes as soon as a marker is seen |
| Move (`moveBlocks` wrap) | old/new capture | no hook; same-UUID analysis above; position repair on next scan |
| Disassembly (Simulated wrap) | WORLD destination protection | observer remove → teardown; BE `onLoad` in world re-validates markers |
| Split (already unwrapped) | child assemblies observed | unchanged + observer per child |
| Allocation/removal (container wraps) | rollback compensation, quarantine | no Fieldwork writes during allocation → nothing to compensate; empty plot already → PENDING via `inBounds`; upstream residue is Sable's responsibility (optional upstream request) |
| Block identity (`MarkerMutationMixin`) | pre-callback fence + transaction | vanilla callbacks → invalidate → PENDING → rescan; mixin's isolator role retired (see §7) |

The 8-step protocol, tokens, overlays, `blocked()` barriers, candidate views,
one-shot permits, withheld/quarantine ledgers and allocation compensation lose
their purpose and are removed with the wraps.

## 7. Removal and retention inventory

**Removed (after evidence stages pass):**

- `isolator.AssemblyLifecycleMixin`, `isolator.LoadLifecycleMixin`,
  `isolator.ContainerLifecycleMixin`, `isolator.DisassemblyLifecycleMixin`
  (audit rows 25–28).
- `isolator.MarkerMutationMixin` isolator-fencing role — **retired per S0**
  (vanilla callbacks covered every observed mutation, including Sable-internal
  `moved=true` writes; see the
  [S0 findings](../testing/s0-verified-membership-facts.md)). Its second role —
  transmitter publication indexing for D02 (audit row 29, "index native source
  changes"; `SourcePublications.expect/written/published`) — is a separate
  concern, unaffected: retained for now, or migrated in a follow-up (owner
  item 3).
- Coordinator machinery per §6; `TransitionCapture`, `TransitionPostconditions`,
  `TransitionPublication` reduce to verifier/scan helpers. The `missing` queue +
  `retryPending` loop evolves into the verification scheduler.

**Retained unchanged:**

- Create/Simulated decision-point hooks (`RedstoneLinkNetworkMixin`,
  `SimulatedReceiverMixin`, `TrainConditionMixin`, network registration/
  publication mixins): the product decision points with no public policy seam —
  the irreducible core.
- Controller/session/lectern mixins: out of scope here (broader vanilla targets
  are a separate, later R3-surface evaluation).
- `IsolationRegistry` (re-states as the cache of §3), `WirelessRefresh` and the
  publication layer (re-triggered by verification events), `SourcePublications`
  D02 machinery (epoch re-key), binding layer (teardown on observer removal via
  the existing reset path), visuals (`VisualUpdates`, low-frequency),
  `IsolationRuntime.markers` scan, vanilla marker callbacks.

**Contract invariants re-checked:** 1–7 all hold under this model (no scanning
during evaluation; reconstruction from block identity becomes the normal path;
isolation still ends only with the last isolator leaving, via a full-coverage
re-scan). D01 is unchanged: lost upstream data still reconstructs as WORLD
after a trustworthy scan; this proposal neither worsens nor fixes that deferred
boundary.

## 8. Requested amendments (apply only after approval + implementation)

| Document / clause | Current | Requested |
|---|---|---|
| behavior-contract L277 | "Build the initial position set atomically during assembly/load before making endpoints queryable." | Endpoints are queryable at all times; unverified membership resolves PENDING; verified sets publish from cold-path scans under §4 rules. |
| behavior-contract L278 | "Register and unregister isolators on placement, replacement, player break, explosion, split/reassembly, unload, disassembly, and server stop." | These observations invalidate or repair verification state; cold re-verification bounds silent paths. |
| behavior-contract L285–289 | container-removal footprint/barrier paragraph | Observer-driven teardown; no live-plot postcondition validation (no barrier exists to validate). |
| behavior-contract L290–294 | allocation-failure compensation/quarantine paragraph | Fieldwork holds no state during allocation; failed/partial allocations resolve via the plot-bounds PENDING branch; upstream residue is Sable's responsibility. |
| V1 §8 (whole section) | 8-step transaction protocol, T+1 settle (L246) | Superseded by this document's §§4–6; settle deadline becomes event-driven repair + cadence backstop. |
| V1 L225 observer-timing facts | documented observation | Retained verbatim; elevated to a load-bearing assumption pinned by acceptance probes. |

Not amended: behavior matrix (L107–115), invariants (L118–126), controller
tier, Core Model/pair policy (L184–250), D01/D02/D03.

## 9. Residual risks

| Risk | Direction | Bound | Mitigation |
|---|---|---|---|
| Stale WORLD claim via a silent mutation path (raw chunk writes — theoretical; in-ship build/explosion closed by S0) | Dangerous | Cadence revalidation (≤M ticks) + coverage-basis invalidation | S0 (2026-12-24) found no silent mutation path: every observed mutation was event-covered. M=200 backstop stays; no invalidation-hint wrapper needed |
| Materialization race (scan mid content-restoration) | Dangerous if unguarded | R1 guard + full coverage | S0 confirmed synchronous materialization within the triggering call on every exercised path; guard set to one tick; S1/S2 acceptance pins it |
| Partial plot coverage on very large ships | PENDING latency only | Coverage-gated WORLD; chunk-load-triggered re-scan | Cadence; owner-accepted windows |
| Behavioral assumption drift (observer timing, coverage semantics, tick seam) | Silent | — | Assumptions become acceptance-testable phases instead of load-time mixin descriptors; upgrade governance (artifacts.lock + audit re-run) still applies to remaining mixins |
| Loss of proactive cleanup of failed Sable allocations | Upstream hygiene | Query path already fail-safe | Optional upstream API request; no longer blocking |
| PENDING windows (a few ticks) | UX | Owner-approved 2026-12-24 | — |

Traceability note (owner criterion): answering "why is this endpoint WORLD?"
becomes "cache entry, its verification basis, and any invalidation since" —
one concept, instead of mixin → token → overlay → candidate → barrier →
publication → refresh → registry. Failure vocabulary collapses from
"transaction mid-flight/quarantined" to "claim stale, bounded, safe-direction".

## 10. Verification plan

- **S0 — empirical probes (test-only, no production changes). Completed
  2026-12-24: [S0 findings](../testing/s0-verified-membership-facts.md).**
  Covered in-ship placement/break, in-ship explosion (synchronous survival +
  event-covered async split aftermath), holding unload/reload round-trip,
  `SubLevelObserver.tick` invocation (every server tick), assembly/load
  synchronicity (confirmed synchronous), coverage semantics (plot-reported
  loaded chunks as the source; no externally inducible partial coverage;
  marker visibility inside a multi-chunk plot confirmed; expansion via
  event-covered split) and the artifact-hash re-confirmation.
  Parameter outcomes are folded into §4, §5 and §11.
- **S1 — shadow reconcile (new acceptance phase). Completed
  2026-12-24: 28/28 assertions under `verifyFieldworkAcceptance
  -PacceptancePhase=s1`; results, findings and the exit-criteria verdict are
  recorded in the [production acceptance
  record](../testing/redstone-link-isolator-acceptance.md) (section "Verified
  membership S1 shadow reconcile — 2026-12-24").**
  Tooling-only; production main, the eager registry and the shipping JAR are
  untouched. 1120 per-tick eager-vs-lazy samples across the lifecycle matrix:
  zero dangerous-direction divergences; 8 safe-direction opens, 8 heals, 0
  direction changes, 0 unresolved at exit. Cadence revalidation fired at
  exactly M=200 ticks and republished within the scan budget; S0-F9
  re-confirmed (no partial coverage, no coverage-lost demotion). Exit criteria
  met except the cadence-bounded self-heal for one safe divergence that
  persisted 203 ticks; its root cause is identified and assigned to S2.
  **S2 inputs from S1:**
  (a) R1's coverage basis must stop requiring `getBoundingBox().contains(getCenterBlock())` —
  plot bounding boxes are content bounds and can exclude the center anchor by
  design, fail-closing a legitimate WORLD plot to UNDETERMINED. In every
  observed pairing the bbox chunk positions were a subset of the plot
  holders' loaded-chunk positions, so S2 should decide coverage as "every bbox
  chunk position is a loaded holder position", keeping the UNDETERMINED
  fail-closed path.
  (b) Deferred scans need a backoff: while coverage stays unconfirmable the
  scan re-enqueues every tick (205 deferred scans for one craft over 203
  ticks) — bounded O(1) per craft per tick, but a permanently unconfirmable
  plot must not spin.
  (c) The flip must verify event-coverage parity: S1 invalidation arrived via
  the phase-gated trace mixin; S2 production invalidation uses real lifecycle
  events.
  (d) Marker migration across a split boundary was not exercised by the S1
  fixture (the isolator stayed with the parent) and remains uncovered until
  S2.
- **S2-A — production-cache shadow parity. Completed
  2026-12-24: 31/31 assertions under `verifyFieldworkAcceptance
  -PacceptancePhase=s2`; recorded in the [production acceptance
  record](../testing/redstone-link-isolator-acceptance.md) (section "Verified
  membership S2-A shadow parity — 2026-12-24").** The shipping
  `VerifiedMembership` cache runs beside the unchanged eager registry, driven
  only by production wiring (`FieldworkChunkEvents` begin/tick,
  `IsolationRuntime.markerChanged` invalidation; no Sable lifecycle mixins);
  the query path stays on the eager registry until S2-B. The driver diffs the
  cache against a ground-truth oracle computed from live block state, not the
  eager registry: 1120 per-tick samples, zero dangerous-direction
  divergences, 8 safe opens all healed within 3 ticks — S2 input (a) resolves
  finding-1 (coverage FULL only, zero undetermined). Input (c) parity
  confirmed through production invalidation (11 `marker.invalidate`); cadence
  revalidation enqueued/run 2/2. Input (d) remains uncovered: the fixture
  split still keeps the isolator with the parent. The proactive chunk
  load/unload coverage seam is deferred with recorded rationale until the
  wraps retire. Regressions with the cache active: core 8/8, s1 28/28,
  lifecycle 33/33.
- **S2 — staged flip. S2-B (query-path flip) completed
  2026-12-24:** `ScopeResolver.craft()` answers from the verified cache once
  membership has begun (eager registry only before the first begin), and the
  full acceptance matrix re-ran green on the flipped tree — recorded in the
  [production acceptance record](../testing/redstone-link-isolator-acceptance.md)
  (section "Verified-membership S2-B query-path flip — 2026-12-24"). The
  synchronous acceptance drivers leave entries UNVERIFIED mid-tick, so a
  driver-side `MembershipSettle` advances the scan loop before query clusters
  that compute latched refreshes/packets; production code never calls it and
  deny-when-unknown is untouched. Remaining S2 work: retire the wraps one at a
  time as parity holds — B2 retires the `MarkerMutationMixin` isolator role
  (§11-3) keeping the D02 publication wrap, B3+ retires the lifecycle wraps —
  re-running the existing acceptance phases (network/refresh/movement/
  lifecycle/…) at each step. Barrier-specific lifecycle phases become
  verification phases; expected-unsafe controls re-baseline against unchanged
  D01.
- **S3 — removal.** Delete the four wraps, coordinator machinery and amended
  clauses; update mixin audit, acceptance record, AGENTS.md phase list and
  CHANGELOG. Shipping-JAR isolation checks (`check`) must still pass.

## 11. Owner decisions (2026-12-24: all five approved)

1. **Contract amendments approved in principle.** The §8 amendments apply
   only after S2/S3 implementation lands; V1 §8 remains the model until then.
2. **Cadence parameters are placeholders pending S0**, not final values.
   Decision logic: if S0 excludes silent mutation paths, M may grow to save
   scan cost; if a silent path exists and is event-coverable, the item 3
   invalidation-hint wrapper covers it immediately and M stays large as a
   backstop; if a silent path exists and cannot be event-covered, M shrinks
   (order of 40–100 ticks) as the remaining lever. The two-tick
   materialization guard is likewise fixed or relaxed by S0's
   assembly/load-synchronicity findings.
   **Resolved by S0 (2026-12-24): the event-coverable branch.** No silent
   mutation path found; M=200 stays as a backstop; no invalidation-hint
   wrapper needed; the materialization guard relaxes two ticks → one tick
   (synchronous materialization confirmed on all exercised paths).
3. **MarkerMutationMixin deferred to S0 by design**: retire the isolator
   role outright, or keep a pure invalidation-hint wrapper (audit row 29's
   D02 transmitter-indexing role is unaffected either way).
   **Resolved by S0 (2026-12-24): retire outright.** Vanilla callbacks
   covered every observed mutation, including Sable-internal `moved=true`
   writes; no invalidation-hint wrapper is needed. The D02
   transmitter-indexing role is retained unchanged.
4. **S0 (test-only) authorized** as the first executable step. Executed
   2026-12-24 (runs 1–6, 14/14 assertions); the owner reviewed the findings
   and parameter implications the same day and **approved all S0 outcomes**
   (M=200 stays; one-tick materialization guard; `MarkerMutationMixin`
   isolator-role retirement after S2/S3; R1 coverage source
   `getPlot().getLoadedChunks()` + `getBoundingBox`), authorizing S1
   (shadow reconcile) to begin.
5. **Sable upstream wishlist downgraded** from blocking to optional.

## Appendix A: Evidence index

- Production code: `ScopeResolver.java:19–58`, `IsolationRuntime.java:26–85`,
  `TransitionCoordinator.java:103–166, 545–590`, `TransitionPublication.java:21–60`,
  `FieldworkChunkEvents.java:9–32`, `IsolatorBlock.java:39–48`,
  `IsolatorBlockEntity.java:13–15`, `MarkerMutationMixin.java:20–79`.
- Contract/design: behavior-contract L254, L277–300; V1 §8 L213–258 (esp.
  L225, L246); mixin audit rows 18–48.
- Jar facts (constant-pool inspection of `sable-neoforge-1.21.1-2.0.5`,
  SHA-256 `c8710f85…7e7ab` confirmed equal to `smoke/artifacts.lock`,
  2026-12-24): `SubLevelObserver`
  methods, `SubLevelRemovalReason` values, `SubLevelContainer.addObserver`,
  `SableSubLevelContainerReadyEvent`, absence of BlockEvent/Explosion handling.
- Owner decisions: N6 soft (few-tick windows acceptable), traceability as
  evaluation criterion — 2026-12-23/24 discussion.
- S0 probe evidence (2026-12-24): [S0 findings](../testing/s0-verified-membership-facts.md)
  — 63-event fact dump, 14/14 assertions, six independent runs with identical
  shared-stage sequences. Probe source under `src/tools/acceptance/`
  (`S0ProbeAcceptance`, `S0Probe`, `S0TraceMixin`, `S0ChunkTraceMixin`);
  phase-gated on `fieldwork.acceptance.phase=s0`, excluded from shipping JARs.