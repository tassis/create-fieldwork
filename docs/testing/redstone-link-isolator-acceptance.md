# Redstone Link Isolator — Production Acceptance Record

## Status and evidence boundary

Recorded through 2026-12-27. Production main implements the verified-membership
cache as the sole scope authority (R1 removed the eager transaction layer), the
actual isolator/BE and recipe, Create/Simulated filters, per-receiver scoped
refresh, two-tier controller routing with event-driven reconciliation,
fixed-WORLD train conditions, block-driven binding re-indexing, the development
scribing-table slice and client
Ponder teaching below. Client/GUI, multiplayer, real-explosion and complete
lifecycle acceptance remain incomplete.

### Integrated client radio and block visibility 2026-12-27

`./scripts/verify-ponder-docker.sh -PponderRadioSmoke` runs a real development
client and integrated server in a disposable creative flat world. These runs
used Xvfb, Mesa software rendering, the default textures and an 854×480 window
on the pinned stack. The 22-Mixin working tree corresponds to the JAR below.
An isolated 20-Mixin comparison replaced the controller interaction and link
publication hooks with events and a Create behaviour (comparison build SHA-256
`936486afbb960c9fa229594305fa8612c1b5070ad713aedf219273a70bb4a3aa`).
Both clients loaded development classes. The comparison is experimental;
direct third-party calls to `Item.onItemUseFirst` bypass its interaction events.

The fixture supplies the platform, inventory, frequencies, glue and camera.
Client item use places the circuit components, switches receiver mode, toggles
levers, binds the controller and operates the lectern. Assembly and controller
input use the native packets directly. No manual block resend, renderer reset
or wireless refresh runs during observation. The two craft and WORLD share one
frequency pair. Checks cover public power, independent craft power, ordinary
handheld input, smart handheld and lectern input, removing and replacing B's
only isolator, return to public power and five further powered cycles on A.

The driver independently locates each craft on both sides, compares UUIDs,
positions, decks, components, marker block entities, ACTIVE, lever and lamp
states, and verifies the old WORLD footprint is empty while assembled.
Server receiver strength must agree with the lamp. Each checkpoint requires
four consecutive matching client ticks and three matching rendered frames.
The overhead pixel checks sample the two markers and three lamps. The two
lectern close-ups record frames and check circuit state without pixel assertions.
The report records transient gaps separately from eventual recovery. `matchTick`
marks the start of the final run of matching frames, in client ticks since the
action. The log's `gap` counts client ticks from the server reaching the expected
state until both sides agree. Sampling includes scheduling and readback overhead.

An earlier tick-only capture showed both assembled rows missing in the 20-Mixin
client despite matching block state. A tick can reuse the previous framebuffer.
In the first frame-by-frame comparison both variants reached all 32 checkpoints.
Each showed one blank frame on each of seven disassemblies and recovered on the
next render. Neither showed a blank assembly frame in that pair of runs.

The final driver holds still for at least 40 client ticks after each initial
assembly. Both variants again reached 32/32. On the 20-Mixin run, A and B
disappeared for eight and seven consecutive frames. For A both sides agreed
by tick 4; the row was absent from frame 3 (tick 20) through frame 10 and
returned on frame 11 (tick 54). B returned at tick 27. The 22-Mixin run
showed no assembly gap. On disassembly, the client data followed the server
by 0–3 client ticks for 20 and 0–2 for 22. Each
disassembly still had one blank frame. Sable logged two movement packets
for a non-existent sub-level on 20 and none on 22. The clients experienced
different host load; these timings cannot rank the builds.

Running both clients concurrently on the same host reproduced the assembly
gap on **both builds**. Each reached 32/32, with matching client and server
data before each initial blank frame. A disappeared for five frames and B
for seven on each build. The rows returned without interaction at ticks
64/47 (20) and 57/42 (22) after the respective assembly actions. The five
subsequent powered assemblies showed no gaps. All seven disassemblies on
each build had one blank frame. Sable logged two movement errors on 20 and
five on 22. Both integrated servers saved all dimensions.

A separate control removed Fieldwork from the runtime and checked its absence
in the mod list. It substituted gold blocks for the isolators and expected
public power throughout. All 18 control checkpoints converged. The first two
assemblies showed five and four consecutive blank frames respectively, after
the craft data already matched on both sides. Both rows returned without
further input. Each of seven disassemblies also showed a one-frame gap.
This reproduces the symptom without Fieldwork; it does not identify a specific
renderer or packet as the cause. The control differs in block types and routing.
No persistent loss was observed. The owner confirmed that a brief visibility
gap during assembly is expected and acceptable. The driver still records gaps
and requires recovery. Hardware rendering, multiplayer and physical input through
the assembler GUI and control keys remain untested. The ordinary integrated
`en_us` and Create-only `zh_tw` visual checks also passed with the new driver
installed and radio checks disabled. Mesa logged unsupported GLSL 4.60.

### Controller mutations and lectern removal — 2026-12-27

Docker `clean build` and a subsequent `build` passed shipping isolation and
produced the same 0.1.0 JAR, SHA-256
`ae965ade505d6260ae6ae4480d7e111b172dbd26efa2509739b1d309c5e5744a`.
JUnit: 151 passed, zero failures, errors or skips. Archive inspection verified
the license, test-driver exclusion and 22 strict Mixin classes (17 common,
five client). The [controller audit](main-mixin-audit.md#controller-mutation-and-removal-checks-2026-12-27)
now has ten controller classes. Their 26 injection methods include one new
`pickSlot` return and omit the former `SmartBlockEntity.setRemoved` injection.

The previous build left both Create and Simulated receivers at 15 after
the survival pick packet selected stone from storage. A direct spectator
change also left the Create receiver at 15. Both cases performed zero
endpoint checks. Each now checks the one active endpoint, withdraws both
outputs before returning and allows a fresh valid press. Direct hand clears,
offhand slot 40 with hotbar slot 4 selected, and the ordinary spectator path
also passed. With one endpoint, identical inventory replacement fell from
42 checks to three. An unrelated storage write and an empty indexed
removal each fell from one to zero. These are work counts; elapsed time
and TPS were not measured.

Three isolated runs compared lectern removal with a receiver that invalidates
the same position on loss of power. The original Mixin let all 32 capability
listeners finish before the receiver callback. A prototype that withdrew
power inside a capability listener observed only six completed notifications
in one run; listener order is unspecified. The selected Create behaviour
observed all 32 and a second notification for each. The combined build also
verified single attachment across repeated inputs, live invalidation,
`clearRemoved` and removal again without a new packet, and actual chunk
cleanup with a remote WORLD receiver. Other mods' behaviour ordering remains
untested.

Twelve production-main phases passed (832 assertions, counting the expanded
network run once). Both persistence pairs retained their world across JVMs.

| Phase | Assertions | Phase | Assertions |
|---|---:|---|---:|
| network | 197 | binding | 201 |
| binding-reset | 90 | refresh | 65 |
| controller-index | 50 | controller-work | 13 |
| movement | 71 | lifecycle | 49 |
| seed / reload | 21 / 22 | binding-seed / binding-reload | 28 / 25 |

Integrated `en_us` and Create-only `zh_tw` visual smoke passed, including
three integrated scene replays and disassembly visibility. Both Mesa runs
logged unsupported GLSL 4.60. Hardware rendering and real multiplayer
remain pending.

### External input checks — 2026-12-27

The Docker `clean build` passed 151 JUnit tests (zero skipped, failed or
errored) and shipping isolation. A subsequent `build` after the reload
fixture change produced the same 0.1.0 JAR, SHA-256
`b15ca68257c5bc80333dbd68c32313752c765477ed3c20ece38de7f91d722ec9`.
Archive checks confirmed the license, both strict Mixin configurations
(18 common, five client) and exclusion of both test drivers. The
[audited hooks](main-mixin-audit.md#external-input-checks-2026-12-27)
retain their existing injection points.

Before the fixes, isolated probes reproduced these null dereferences:

- Removing the Sable container temporarily during a server query reached
  `inBounds` on null. The fixture restores the original field in `finally`;
  it simulates a missing handle without claiming a normal unload clears it.
- An external link that lost its position reached Sable's projection with
  a null vector. A manual controller position update with null followed by
  a real press failed copying the previous position. A null frequency also
  failed during construction of the immutable refresh selection.
- The registered two-argument menu factory passed a null buffer to
  `ScribingTableMenu`. The regression covers absent data, a seven-byte
  position and a complete position.
- An undeployed offhand schematic with a filename and no bounds reached
  `DeployTool.updateSelection` with null bounds. This required the actual
  `CreateClient.SCHEMATIC_HANDLER`; a separate handler only demonstrated
  incorrect activation.

After the fixes, 21 production-main phases passed (1,688 assertions):

| Phase | Assertions | Phase | Assertions |
|---|---:|---|---:|
| network | 188 | refresh | 65 |
| movement | 71 | lifecycle | 49 |
| split | 100 | packed | 45 |
| schematic | 374 | s0 | 12 |
| revalidate | 20 | transitions | 52 |
| retry | 17 | binding | 181 |
| binding-reset | 90 | controller-index | 50 |
| controller-work | 13 | seed / reload | 21 / 22 |
| binding-seed / binding-reload | 28 / 25 | scribing / scribing-reload | 240 / 25 |

Missing container, position, frequency and schedule data checks cover
denial, HIGH/LOW deferral and recovery on a valid update. Each persistence
pair retained the seed world across separate JVMs. The original reload
fixture twice reached its 40-server-tick deadline with print progress at
10 and 19. The fixture now checks native chunk ticking eligibility after
each server tick, allowing up to 200 startup ticks and requiring progress
on the next tick once ready. Two fresh pairs waited 16 and 22 ticks and
then completed the remaining 11 consecutive active ticks with one book
consumed. Production job timing is unchanged. The table counts one pair.

Create-only `zh_tw` and integrated `en_us` Xvfb/Mesa runs passed missing
bounds in both hands (deployed and undeployed), valid hand priority and
fallback, cooldown clearing, mask invalidation and the Print-only menu.
The integrated run also passed three scene replays and disassembly
visibility. Both logged unsupported GLSL 4.60. Sable again logged a movement
packet for an absent sub-level during disassembly. No null or index
exceptions appeared in the passing phase or client logs.

These checks cover Fieldwork's handling of the specified inputs. A provider
that throws from a getter, changes its answer during a projection or fails
before a Fieldwork hook runs remains outside the evidence. Hardware rendering
and real multiplayer were not exercised.

### Mixin reduction — 2026-12-27

The pinned Docker `clean build` passed 150 JUnit tests with no failures,
errors or skips. Shipping isolation passed. The default 0.1.0 JAR SHA-256
is `f47914c64384c0dfdc94bd3342146b33ea9d1d34d3b27c38992e089c340c99ed`.
Both strict configurations in the JAR match source: 18 common and five
client entries. The old result-slot Mixin and handler accessor are absent.
See the [omission and replacement evidence](main-mixin-audit.md#removal-tests-and-replacements-2026-12-27).

Twelve production-main phases passed (1,087 assertions): binding-reset 90,
binding 181, controller-index 50, controller-work 13, packed 45, network 167,
schematic 374, movement 71, seed/reload 21/22 and binding-seed/binding-reload
28/25. Each pair used separate JVMs and kept its seed world.

- The native 2×2 and 3×3 menus now exercise pickup, quick move, hotbar swap
  and throw. The throw path inspects the dropped item itself. Each managed
  extraction consumes one input, revokes the old ID and preserves the name
  and channels. Closing a preview leaves the ID valid. An injected revocation
  failure leaves a single pending shift-take result that can be retried.
- The attached transmitter test confirms LOW initially, defers it between
  the data read and registration, then confirms it for the unpowered link.
- Both Xvfb/Mesa clients (Create-only `zh_tw` and integrated `en_us`) checked
  actual handler selection and cooldown clearing. A one-block template hid
  matching stone and restored the ghost mask entry to visible on the next
  comparison tick after substitution with dirt. This checks mask state,
  not rendered pixels. Both checked the Print-only table. The integrated
  run also passed three Ponder replays and disassembly visibility.

Mesa reported unsupported GLSL 4.60 at startup. The first Create-only run
logged two `ClosedChannelException` messages after reporting success and
starting shutdown. A separate rerun passed without those exceptions.
Third-party crafting menus and listener ordering, hardware shaders and
real multiplayer remain outside these checks.

### Lectern removal and assignment — 2026-12-27

The preceding compatibility candidate failed two new `network` checks.
Calling `setRemoved()` on a private lectern caused a lookup to create a
replacement at the same position. In a separate run with that assertion
omitted, `LevelChunk.clearAllBlockEntities()` returned with a WORLD receiver
in another chunk still powered at 15. Both tests used real controller input.
The second test invokes the native cleanup loop in an otherwise empty
fixture chunk; it does not wait for a player to unload the chunk by distance.

With the hook on Create's `SmartBlockEntity` and a non-creating identity check, the
private lectern had no replacement and the WORLD receiver fell from 15 to
0 before cleanup returned. A missing player with a live WORLD lectern
still retained power until Create stopped use. An injected failure after
the native program write preserved that write for a plain assignment.
An incoming pending reset without a device ID protected the old program,
and the managed assignment test retained the previous ID and channels.

The pinned Docker `clean build` passed 150 JUnit tests and shipping isolation.
Default 0.1.0 JAR SHA-256:
`ab00e6d903d95d5554b11e277e7980475c9102742a211b70df245133d718eef1`.
Production-main phases passed: network 167, binding 181, binding-reset 52,
movement 71, controller-index 50, lifecycle 49 and independent-JVM
binding-seed/binding-reload 28/25. The integrated English visual driver
passed hand selection, three Ponder replays, the Print-only screen and
post-disassembly visibility. Mesa llvmpipe reported unsupported GLSL 4.60
at startup; Sable logged three movement packets for a non-existent sub-level
during disassembly. These checks do not cover hardware shaders or multiplayer.

### Mixin compatibility and controller retries — 2026-12-27

The original `controller-index` diagnostic used two server players. After an
injected refresh failure on A's frequency, a second fault escaped through B's
`Inventory.setChanged()` even though B had no controller. The permanent
regression checks that B neither runs nor consumes A's retry, including when
B has a separate frequency to refresh. It also injects a repeat failure at
server post-tick and checks recovery without a new input. This reproduces
fault propagation under injection; it does not establish its frequency in play.

`binding` checks the actual receiver after a committed inventory change and a
failed pre-transfer withdrawal. It exercises both drop packets, hand swap,
hotbar selection and direct equipment replacement. `controller-index` compares
radio identities across a failed manual insertion. `network` checks that a
custom endpoint remains registered when another receiver throws after
insertion. Train checks interrupt the prepared query, change the frequency
during a source read and nest a cached LOW inside HIGH.

The pinned Docker `clean build` passed 150 JUnit tests and shipping isolation.
Default 0.1.0 JAR SHA-256:
`f31e5245b883f7ce06f4708702b12bb2dfa1cc0a689fb9f4ded738563fa3e505`.
Thirteen production-main phases passed: network 160, controller-index 50,
controller-work 13, binding 181, binding-reset 52, packed 41, schematic 374,
movement 71, refresh 65, seed/reload 21/22 and binding-seed/binding-reload
28/25. Each reload used a separate JVM and retained its seed world.
The managed receiver read 0 after a retried inventory withdrawal and 15
after a failed pre-transfer withdrawal restored the session.

The Xvfb/Mesa visual driver passed in Create-only `zh_tw` (one screenshot)
and integrated `en_us` (21 screenshots, three Ponder scenes replayed). Both
ran `SchematicHandler.tick()` with two same-name stacks and verified main
hand, offhand slot 40, main hand again and deactivation with empty hands.
Both checked the Print-only table. During the integrated run Sable logged
one movement packet for a non-existent sub-level. The client and server
both observed the two inactive isolators after disassembly. This check
does not establish packet ordering, live multiplayer behavior or interactive
schematic deployment and rendering. The 854×480 table captures crop the
outer edges of the interface, so they do not establish full layout fit.

### Interrupted allocation — 2026-12-27

Fieldwork leaves allocation cleanup to Sable. This supersedes the historical
rollback checks below. With the previous coverage rule and the allocation
wrapper disabled, an interrupted empty plot could reach WORLD when the
membership scan ran before upstream removal. In a separate server-tick probe,
Sable removed the failed holding load by the next tick. Immediate retry could
collide with the occupied plot. Neither cleanup timing nor retry success is a
Fieldwork guarantee.

The lifecycle fixture injects observer failures during direct allocation and
holding load. It accelerates the membership clock for 202 steps before fixture
teardown, covering the 200-step retry while leaving Sable's clock unchanged.
The driver removes any remaining fixture through Sable before retrying the
retained load. This isolates membership recovery from upstream rollback.
With the wrapper disabled and the old coverage rule restored in a separate
checkout, the new test failed at `direct published at membership tick 1`.
With the holder check, both paths stayed PENDING, the outside receiver read
zero, and the reloaded craft recovered its actual marker and PRIVATE scope.

Pinned `clean build` passed (150 JUnit tests, shipping isolation). The
default 0.1.0 JAR SHA-256 was
`6cb597bd13864f62788851f59abff1ce0cc05792148c573feede4a5a6fc1b41b`.
Production-main headless phases passed 318 assertions: lifecycle 49,
revalidate 20, split 100 and network 149.

### Bounded owner checks — 2026-12-26

The [membership backstop](../design/verified-membership.md) now checks up to
16 due owners per tick. The lifecycle driver temporarily detached only the
membership observer during removal of 33 real Sable allocations, then restored
it. This simulates missed notifications; no upstream notification loss was
observed in normal play. The driver advanced the membership clock directly.
Scope resolution denied a missing owner before eviction. All 33 entries
remained cached at tick 5,999; the next three ticks detected 16, 16 and 1
missing owners. Reusing the last UUID required fresh verification. The live
replacement survived the next round and was evicted after a second simulated
miss. Normal notified removal was immediate.

Docker `build` passed (150 JUnit tests and shipping isolation). The pinned
production-main runs passed 500 assertions: lifecycle 45, revalidate 20,
transitions 52, retry 17, network 149, binding 174, seed 21 and reload 22.
The local 0.1.0 JAR SHA-256 was
`a27e71553db7d82220f1531f54c5299fbc755aee40c1b99eb9b6c2913f18bda5`.
The counts measure scheduling and behavior. No MSPT benchmark was run.

### Natural server tick checks — 2026-12-26

These checks exercise production main on Minecraft 1.21.1, NeoForge 21.1.257,
Create 6.0.10, Sable 2.0.5 and Aeronautics bundled 1.3.2. The driver prepares
the initial signal and forces the world chunks for its assemblies. After the
operation under test it observes normal server ticks without advancing
membership, registering endpoints, retransmitting to repair output or forcing
visual updates. The older synchronous lifecycle and split fixtures still use
setup helpers. Their counts alone cannot establish convergence times.

- **Refresh failure.** A driver fault at the entry to the production
  post-tick receiver refresh threw twice. An early run showed that an
  unrelated successful publication reset the failure count. After correction,
  the warnings reported attempts 1 and 2 with delays of 10 and 20 ticks.
  The affected source answered PENDING and the receiver retained 9.
  An independent craft published 15 on the second failure tick. After the
  fault cleared, the original receiver recovered to 15 at +31 after marker
  removal. This covers failure before a write. Partial writes and a
  permanently throwing receiver were not exercised.
- **Revalidation.** A two-block assembly reached WORLD at driver tick 22.
  The query at 221 did not cause an early completion. The query at 222
  enqueued the check, which finished at 223. Of 24 new live assemblies,
  12 were still waiting when eight more arrived. All 32 subsequently reached
  WORLD. The isolator placed at 226 was indexed PRIVATE at 228. Removing it
  invalidated the claim immediately and WORLD returned at 229. The driver
  deliberately saturated the queue. Ordinary play has not demonstrated
  starvation. The 200-tick threshold is query eligibility, with queue time
  measured separately.
- **Split.** Removing a beam block triggered native heatmap splitting.
  The moved Create receiver retained its previous 15 at +1 (PENDING) and
  +2 (WORLD) while absent from the network. At +3 it registered and reported
  0 without another source or 9 with the weaker WORLD transmitter. Changing
  the original PRIVATE source to 12 left each result unchanged.
- **Disassembly.** In both cases the parent returned to the world with
  ACTIVE still set and the transmitter unregistered. At +1 ACTIVE cleared,
  the transmitter registered and the receiver reported 15 through +7.
  These are observations on the pinned stack, without a fixed settle deadline.
- **Packed transmitters.** The real serializer consumed synthetic
  `keepPacked` flags. During unresolved registration both High and Low
  waited unless another WORLD positive completed High. At +4 the restored
  transmitter was registered at strength 15. The train condition saw WORLD
  power, accepted Low for PRIVATE-only and reconsidered the pending context.
  The test does not measure how often packed loading occurs in play.
- **Dimension separation.** The lifecycle driver placed the same UUID in
  Overworld and Nether containers simultaneously. The Nether claim became
  PRIVATE, invalidated, returned to WORLD and was removed while the Overworld
  entry remained WORLD. These are synchronous membership checks.
- **Coverage boundary.** Static inspection of Sable 2.0.5 found additions
  in `LevelPlot.addChunkHolder` and clearing in `LevelPlot.onRemove`.
  No independent live-plot chunk unload was reproduced or simulated.
  Whole-craft removal and reload are separate scenarios. The
  [membership rules](../design/verified-membership.md) retain the coverage
  gate for marker-free WORLD publication.

The Docker wrapper ran `clean build` with Java 21 and Gradle 9.2.1.
JUnit passed 150 tests with zero skips, errors or failures. Shipping
isolation passed. Both packaged mixin configurations require all injections
by default and the JAR includes the repository license. The local
`create_fieldwork-neoforge-1.21.1-0.1.0.jar` SHA-256 is
`daf3e4d6c1f047c7413c6881dd032b4f20942b68c2108553feb6f7b83239660c`.
The following 21 production-main phases passed with complete saves and
server-state close. Each reload used a separate JVM and the preceding world.
The 1,571 assertions include repeated driver preconditions.

| Phase | Assertions | Phase | Assertions |
|---|---:|---|---:|
| retry | 17 | revalidate | 20 |
| transitions | 52 | packed | 41 |
| lifecycle | 33 | network | 149 |
| refresh | 65 | split | 100 |
| binding | 174 | binding-reset | 52 |
| binding-seed / binding-reload | 28 / 25 | seed / reload | 21 / 22 |
| controller-index | 41 | controller-work | 13 |
| movement | 71 | s0 | 12 |
| schematic | 374 | scribing / scribing-reload | 237 / 24 |

The network and refresh phases include Simulated receivers. The new
heatmap timing measurements use Create receivers. No client, multiplayer,
packaged-server or performance run is claimed here.

### Verified-membership rollout and R1/R2 acceptance — 2026-12-24/25

The lazy [verified-membership model](../design/verified-membership.md) replaced
the eager transaction layer in stages, then the eager layer was removed:

- **S0 (2026-12-24, test-only probes).** Empirical facts fixed the parameters:
  M=200 cadence, one-tick materialization guard, `MarkerMutationMixin`
  isolator-role retirement and the coverage source. Recorded in the
  [S0 facts](s0-verified-membership-facts.md).
- **S1 / S2-A / S2-B (2026-12-24, shadow → flip).** The cache ran beside the
  eager registry (S1: 28/28, zero dangerous-direction divergences), then
  against a ground-truth oracle (S2-A: 31/31, finding-1 resolved, max safe heal
  3 ticks), then `ScopeResolver.craft()` flipped onto the cache (S2-B) with the
  full matrix green. The S1/S2 shadow drivers and their phase-gated trace mixins
  were removed with R1.
- **R1 (2026-12-25).** The eager transaction layer was removed entirely:
  `TransitionCoordinator`/`TransitionCapture`/`TransitionPostconditions`/
  `TransitionPublication`, `IsolationRegistry`, the four Sable/Simulated
  lifecycle mixin wraps and the `MarkerMutationMixin` isolator role, and the
  barrier/token/overlay/permit/quarantine/candidate machinery. `build` green.
- **R2 (2026-12-25).** The full acceptance matrix re-ran green on the removed
  tree, plus two correctness fixes found during the run: a standalone
  `AllocationIntegrityMixin` that discards incomplete Sable allocations, and
  block-driven binding re-indexing (`BindingAuthority.reindexCrafts`) that
  compacts grants revoked while a craft was unloaded across a Sable holding
  reload.

R2 full matrix (pinned stack; the verifier confirmed complete saves and state
close for every phase; consecutive-JVM pairs share one world):

| Phase | Assertions | Phase | Assertions |
|---|---|---|---|
| network | 149 | binding | 174 |
| refresh | 65 | binding-reset | 52 |
| movement | 71 | binding-seed / binding-reload | 28 / 25 |
| lifecycle | 26 | controller-index | 41 |
| packed | 19 | controller-work | 13 |
| schematic | 374 | seed / reload | 21 / 22 |
| split | 100 | scribing / scribing-reload | 237 / 24 |
| s0 | 12 | | |

`./scripts/gradle-docker.sh build` passed with JUnit **150** tests (zero
failures/errors/skips) and shipping isolation. The packaged-JAR candidate is
`build/libs/create_fieldwork-neoforge-1.21.1-0.1.0.jar`
SHA-256 `275917bac477d56f1d49000fc561b859581eb29a7186481e5bf165f2328ebf8a`.

The `binding` phase's `binding acceptance fault:` / `binding acceptance error:`
log lines are expected fault-injection assertions (the phase still reports
`Main-only acceptance passed`); they are not failures. Driver-side
`MembershipSettle` advances only the scan loop to its terminal answer before
query clusters; it supplies no scope answer of its own and production never
calls it. One ordering rule is decisive for drivers that run inside a single
server tick: a settle must precede the refresh/packet call that computes a
receiver latch, not merely the assertion that reads it.

Verdict: R1/R2 complete — the verified-membership cache is the sole scope
authority and the full acceptance matrix is green without the eager layer. The
behavior-contract §8 amendments and the V1 §8 supersession are applied.

### Ownership and split regression — 2026-12-20

The current `split` phase requires normal completion. The December 14
exception-catching driver and its counts below are historical. The heatmap
fixture uses real cuts and advances heatmap work directly for deterministic
topology. Its separate radio and recovery fixtures use `ServerTickEvent.Post`
in a disposable world. No probe supplies a scope or receiver answer.

The straight and multi-child cuts conserve blocks and markers, with and
without markers. The bypass beam has 395 remaining blocks. Simultaneous
cuts need no split transaction. Staggered cuts send one now-air position
through ordinary assembly, with one source and one destination position,
two UUIDs and one empty-child removal. There is no 395-position radio root,
retained child registry entry or failed holder. The fixture still counts the
beam for verification. This is work accounting, not a measured speedup.

For each of Create and Simulated, move just the transmitter or just the
powered receiver plus its support, leaving the isolator fixed. Each starts
at 15; change the separated source to 12 in T and 14 in T+1. At ticks
23/28/33/38 the four no-alternative cases read 0; at 43/48/53/58 the
reachable same-frequency source retains 9. The T+2 checks cover the second
change. A negative run without the exact destination Create anchor retained
15 at tick 33 even with a bucket refresh. The fix uses the restored receiver
before native registration, without forcing a native tick or adding it to a
network. Simulated uses its existing cold position index.

Both marker types traverse WORLD→A→A→B→WORLD. Nested writes enroll the
second craft. An injected final publication failure at 60 propagates and
leaves PENDING; by 61 automatic retry has cleared it. A suppressed destination
write then keeps both move ends pending through ticks 62–64 with unrelated
WORLD available. After the fixture restores the missing physical evidence
at 64, both sides settle by 65 without a repair command. This tests local
recovery, not restoration of lost blocks. Removing and reusing the plot
checks actual registry absence separately from the missing-key default.
Twenty lookups after dropping the new live craft's derived entry return
PENDING and queue one key. At 66 the actual marker is private again,
pending count is zero and neither craft nor either position is blocked.
`/fieldwork status` reports pending count and withheld tokens. The intentional
publication fault and incomplete move log unconfirmed output; a log entry is
not proof of withdrawal.

**Executed on the current working tree** (default version unchanged):

```sh
./scripts/gradle-docker.sh clean build verifyFieldworkAcceptance -PacceptancePhase=split
for phase in seed reload binding-seed binding-reload binding binding-faults binding-reset movement controller-work controller-index network refresh lifecycle packed; do
    keep=''
    case "$phase" in *reload) keep=-PacceptanceKeepWorld;; esac
    ./scripts/gradle-docker.sh verifyFieldworkAcceptance "-PacceptancePhase=$phase" $keep || exit 1
done
./scripts/verify-ponder-docker.sh -PponderCreateOnly -PponderVisualSmoke -PponderLanguage=zh_tw
```

| Check | Observed result |
|---|---|
| Clean build and JUnit | 151 tests, zero skipped, failures or errors |
| Shipping isolation | `create_fieldwork-neoforge-1.21.1-0.1.0.jar` SHA-256 `73b096150a2f4294da24bc6716a954b0065915bc0cde206095bb796e858dc46a`; LICENSE, both strict configs, no split wrapper, acceptance probes or research drivers |
| Split, 21.1.257 / 2.0.5 / 1.3.2 | 137 assertions |
| Split, 21.1.268 / 2.0.6 / 1.3.3 | 137 assertions; source trees compared equal |
| Seed → reload; binding seed → reload | 24 → 25; 30 → 27, independent JVMs and retained worlds |
| Binding / faults / reset | 177 / 134 / 57 |
| Movement / controller work / controller index | 74 / 15 / 43 |
| Network / refresh / lifecycle / packed | 174 / 69 / 33 / 24 |
| Create-only Xvfb client | `integrated=false`, zero integration scenes, complete save |

All listed server phases passed the verifier including save and state close.
The full sequence ran serially after an earlier parallel Gradle invocation
timed out on the shared cache lock. Only the split phase was repeated on the
player dependency stack. Create-only is a development client compatibility
check, not a new packaged installer or manual player pass.

The player dependency comparison uses a disposable copy of the **current**
source and build files, the two verified JARs and hashes from the historical
recipe below, and the isolated 21.1.268 verification metadata. Substitute only
the two audited mod dependencies and append their checksums in the copy.
Run `./scripts/gradle-docker.sh -p "$d" -Pneo_version=21.1.268 verifyFieldworkAcceptance -PacceptancePhase=split`.
No version override, player save or release is involved. These fixtures
do not establish the exact actions of the original player or cover client
GUI, multiplayer, real explosions or arbitrary upstream data loss.

### Heatmap split publish conflict — 2026-12-14

**Historical reproduction on both stacks.** The earlier `split` phase passed when it caught the
specific production exception and verifies the retained barriers. This is a
diagnosis of an open failure, not a fix. These were fresh headless development
servers, Minecraft 1.21.1 / Create 6.0.10, with default 200 heatmap steps per
tick. `git diff v0.3.1 HEAD` at `b288a49` changed only `CHANGELOG.md`; the
production source also compared identical to the exported tag (`fd4f40b`).

| Source / NeoForge / Sable / bundled Aeronautics | lifecycle | split |
|---|---:|---:|
| checkout, default local version / 21.1.257 / 2.0.5 / 1.3.2 | 33 passed | 61 passed |
| v0.3.1 / 21.1.268 / 2.0.6 / 1.3.3 | 33 passed | 61 passed |

Both lifecycle baselines ran before adding the split driver and include
deliberate observer/rollback faults. The split runs used real assembly,
removal and heatmap callbacks without injected failures. The verifiers checked
complete saves and server-state close. Pinned `clean build` passed 151 JUnit
tests and shipping isolation; default JAR SHA-256
`c64f0d17fbb84b1a4c7e0c50ac97af979f0cebaae80b268e3244c38330e8481e`.

**Standalone reproducer.** In `SplitAcceptance.bridge(true)`, assemble a
stone beam extending east from the anchor (x=0..390). On its plot add a
bypass at the same height, z=2 for x=1..5 and z=1 at x=1,5. Tick the heatmap
128 times, remove x=2 and 4 on the beam, tick the heatmap once, remove x=3,
then continue ticking (bound 512). No isolator, impact or other craft is
needed. Removing all three before that intervening tick left one READY/WORLD
craft with the same 395 live positions. These are direct heatmap ticks within
the driver, not an integrated-client physics replay.

Both final traces (`SPLIT_TRACE` in `logs/latest.log`) showed:

1. `#30 split` captured 395 non-air positions via `IsolationRuntime.blocks`.
   Sable then called assembly for x=3: `input=1 air=1 captured=0`. The heatmap
   supplied a now-empty position outside that snapshot.
2. `TransitionCoordinator.begin` joins an assembly under split only on
   position intersection. `#31 assemble parent=30 root=true` instead acquired
   its own token. During capture `touch` found the **same craft** held by
   `[30]` and set failed before the frame was pushed. The overlap line
   therefore precedes the begin line. Move joined #31; both callbacks returned
   success with `alreadyFailed=true`. The failed flag short-circuited ledger
   validation. #31 was withheld (2 crafts / 2 positions).
3. Empty child removal (#32, zero positions) succeeded. The split callback
   succeeded and `#30 ledger=true`, but the original craft still had holders
   `[30,31]`. `publish:440` threw `Overlapping transaction remains blocked`
   via `end:322` and `SplitLifecycleMixin`; #30 was withheld (1 craft / 395
   positions). The stack emptied, both tokens remained, the beam and removed
   position were blocked, and both parent and detached child keys were
   blocked and FAILED/PENDING.

The player-version standalone rerun with only `bridge(true)` in `run()` and
the tag's original acceptance mixin JSON reproduced #3 then #2 (13 assertions)
without `SplitTraceMixin` or earlier cases. The six normal cases split off
one or three blocks or two two-block children, with and without end isolators.
All eight child assemblies joined; live snapshots matched actual markers,
blocks were conserved and no failed tokens remained. After explicit removal
the six marked keys read INITIALIZING and eight unmarked keys still read
READY(empty) despite UUID absence. Marked removals also logged queued visual
updates for nonexistent plot holders. Neither observation was necessary for
the standalone conflict.

The reported #85 → #84 stack and outer footprint match this mechanism, but
#85 tracked **three** positions rather than two. Counts are transaction
footprints, not fragment sizes. The original kind, join decision, extra
position and impact trigger remain unproven. No player save, exact event
sequence or integrated modpack replay was available. To attribute that
incident, capture the two tokens' begin/input, first overlap or callback
failure, ledger and publish holders around the split, or supply a disposable
pre-event world copy with reproduction steps.

**Rerun from the repository root** (fresh acceptance worlds; run serially):

```sh
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=lifecycle
./scripts/gradle-docker.sh clean build verifyFieldworkAcceptance -PacceptancePhase=split
grep SPLIT_TRACE run-fieldwork-acceptance/logs/latest.log
```

For the player stack, export the tag, overlay only the acceptance driver and
phase allowlist, and bootstrap the additional NeoForge checksums in that
disposable project. The two downloaded hashes below were also checked against
Modrinth's published SHA-512 values. Run in a shell with `set -e`:

```sh
set -e
mkdir -p .audit
d=$(mktemp -d .audit/split.XXXXXXXX)
git archive v0.3.1 build.gradle settings.gradle gradle.properties gradle smoke/artifacts.lock src LICENSE | tar -xC "$d"
cp -r src/tools/acceptance "$d/src/tools/"
sed -i "s/'lifecycle', 'packed'/'lifecycle', 'split', 'packed'/;s/auditedMods 'maven.modrinth:T9PomCSv:U678xqle'/auditedMods files('sable.jar', 'aero.jar')/;/auditedMods 'maven.modrinth:oWaK0Q19:44pLdPGg'/d" "$d/build.gradle"
curl -fsSL https://cdn.modrinth.com/data/T9PomCSv/versions/fg9dTRz9/sable-neoforge-1.21.1-2.0.6.jar -o "$d/sable.jar"
curl -fsSL https://cdn.modrinth.com/data/oWaK0Q19/versions/demX2roU/create-aeronautics-bundled-1.21.1-1.3.3.jar -o "$d/aero.jar"
cat >> "$d/smoke/artifacts.lock" <<'EOF'
9c199157843bf953a47dff625fc5bb41c01a90538d35ad18e6996bbcb8a617c2 sable.jar
f430c52eedc1a20f7458c9f5b07cc212fe90869bd302c69c6dedf7b75a2a5c9f aero.jar
EOF
./scripts/gradle-docker.sh -p "$d" -Pneo_version=21.1.268 -Pmod_version=0.3.1 --write-verification-metadata sha256 verifyFieldworkAcceptance -PacceptancePhase=lifecycle
./scripts/gradle-docker.sh -p "$d" -Pneo_version=21.1.268 -Pmod_version=0.3.1 verifyFieldworkAcceptance -PacceptancePhase=split
grep SPLIT_TRACE "$d/run-fieldwork-acceptance/logs/latest.log"
```

### Historical direct Sable allocation compatibility — 2026-11-22 (superseded)

Fieldwork now gives a Sable SubLevel allocated outside the normal assembly/load
wrappers its own short transaction before the allocation returns to its caller.
This covers third-party plate-only craft allocation without targeting or depending
on the third-party mod. If allocation throws before returning, Fieldwork uses
Sable's normal removal path and releases a standalone barrier only after the UUID,
plot slot and occupancy bit are all absent without a cleanup exception. Nested
load/assembly failure and any cleanup callback failure remain quarantined; the
original exception is rethrown and a cleanup exception is attached as suppressed.

The production-main lifecycle phase passed **33 assertions** at
`2026-11-22T14:23:08Z`. It covers successful direct rollback, plot reuse, direct
allocation as READY/WORLD, later isolator insertion as PRIVATE, last-isolator
removal as WORLD, nested-load partial cleanup with retained outer quarantine and
post-removal fault fallback with no stranded Sable craft. The verifier confirmed
complete saves and server-state close. `./scripts/gradle-docker.sh build` then
passed in 24s, including JUnit and shipping-isolation checks; the acceptance-only
post-removal fault mixin is absent from the shipping artifact. This is headless
Sable lifecycle evidence, not a player test of Absolute Kinematics controls or
rendering.

The owner subsequently reported that the current candidate completed the intended
single-player path without crashing. The supplied client log records Absolute
Kinematics 1.0.1, Create 6.0.10, Sable 2.0.6, Aeronautics/Simulated 1.3.3,
NeoForge 21.1.257 and Fieldwork 0.1.0. While the owner held right-click to assemble
and disassemble continuously, Sable logged `Received a sub-level movement packet
for a non-existent sub-level` 15 times between 23:11:28 and 23:18:34. The final
seven form a 400 ms cadence during the rapid toggle. The log contains no
`Can't keep up`, Java exception, Rapier panic, unknown tracking-removal packet or
Fieldwork lifecycle error. The integrated server then completed all-dimension saves,
stopped normally and started again; no further instance appears through 23:22:13.

Sable 2.0.5 and 2.0.6 emit this exact line when a movement snapshot names a plot
not present in the client container; that handler logs and skips the entry. Sable
sends tracking creation/removal over TCP but uses UDP for movement snapshots when
connected. Rapid toggling can therefore let a movement snapshot arrive before its
TCP creation or after its TCP removal. Fieldwork does not handle these packets. The
observed bounded bursts and clean restart support a transient Sable packet-ordering
race rather than persisted Fieldwork or Sable state damage. Repetition after input
stops, or an unresponsive replacement craft, would instead match broader open
upstream Sable desynchronization reports
([#589](https://github.com/ryanhcode/sable/issues/589),
[#1582](https://github.com/ryanhcode/sable/issues/1582)) and remains a stop
condition. Neither report currently carries a maintainer diagnosis or resolution.
The exact installed Fieldwork artifact hash and operation count were not captured.
This does not yet establish multiplayer, dedicated-server or broader Sable-version
compatibility.

### Chunk lifecycle callback ordering — 2026-11-22

The lifecycle-hook follow-up found that off-thread chunk load/unload callbacks
could queue older index intent while a newer server-thread callback executed
immediately. Fieldwork now assigns generations in its server-owned state for each
dimension/chunk and lets only the latest callback mutate source-publication,
Simulated-receiver and smart-binding indexes. Closing the server state clears all
unclaimed generations.

`./scripts/gradle-docker.sh build` passed in 24 seconds with **151 JUnit tests**,
including three new ordering checks, and shipping isolation. The production-main
`lifecycle` phase then passed **33 assertions** at
`2026-11-22T14:54:34.970049865Z`; `binding` passed **177 assertions** at
`2026-11-22T14:55:11.625783025Z`. Both completed all-dimension saves and verified
server-state close. These server phases cover ordinary unload/reload, publication,
receiver and binding behavior. The delayed-callback ordering itself is deterministic
JUnit evidence; this run did not naturally induce an off-thread NeoForge chunk
callback race.

### Integration verification — 2026-11-21

The owner accepted the current candidate and authorized committing and merging
the 0.3.0 development work into `main`. A final Docker
`clean build -Pmod_version=0.3.0-dev` passed in 12 seconds, including 148 JUnit
tests (zero failures, errors or skips) and shipping isolation/license checks.
Gradle reused cached compilation and test results. Deterministic generation
checks passed for all three Ponder structures, and the smoke wrapper passed
shell syntax checking. The resulting JAR SHA-256 remains
`c917545d1a90c1f3e99ee41985c3ebd993ebc82dc8c54283eb2c067fa76a1ab3`.
The client/runtime evidence below remains from its recorded execution dates;
broader player acceptance and fresh packaged-JAR smoke remain pending.

## Two-airship teaching and Print-only table — 2026-11-14

### Centered balloon supports — 2026-11-15, 05:54–05:56Z

Both ships' fore/aft fence pillars now lie on each balloon's width centerline,
at x3/x11 and symmetric z4/z8 anchors. Each pillar runs continuously from the deck
to the balloon. The previous side columns are empty. Receiver links moved to the
west sides of their existing lamps, at `(2,3,7)` and `(10,3,7)`, preserving the same
iron-ingot/redstone pair and leaving the rear center pillars clear.

Fresh Docker `clean build -Pmod_version=0.3.0-dev` passed in33s with JUnit148 and
shipping checks. The actual Traditional Chinese client passed three full
scene/replays, exact compiled chapter order, entrance/rotor probes,21 captures and
the real Print-only table UI. Added geometry assertions check all centered fence
cells, removed columns, deck/balloon contact, supported receivers and frequencies.
Render review covered both ships in common and binding chapters.

Current candidate SHA-256:
`c917545d1a90c1f3e99ee41985c3ebd993ebc82dc8c54283eb2c067fa76a1ab3`.
This supersedes the earlier placement candidate. The change is teaching geometry;
no new gameplay server phase or packaged/player pass is claimed here.

### Ship-side lectern placement — 08:20–08:25Z

At the owner's correction, the lectern is now at `(1,3,5)`, directly beside the
isolator `(2,3,5)` along the ship side. Both previous lectern cells are empty.
The hint anchor is offset by `(-4,1,0)` and connected to the lectern by a white
leader line for70 ticks. The active-hint render shows the lectern beside the
isolator, with the hint box outside the deck rather than over the model.

The resource revision passed a fresh clean build; the final hint adjustment
passed Docker build in26s with JUnit148 and shipping checks. The actual Traditional
Chinese client passed all three scene/replays, compiled item order, adjacency and
clearance assertions, entrance/rotor probes,21 captures and Print-only table UI.

Current candidate SHA-256:
`1a561739938f02cc341d18beabffab93a587404d5a6a9d17d029cfe221a47c02`.
This supersedes the earlier bow-corner candidate below. Render review is scoped
to the captured view; broader player/packaged gates remain as recorded.

### Clear lectern and onward smart chapter — 08:08–08:10Z

The lectern moved from `(5,3,7)` beneath the balloon to the open bow corner
`(1,3,3)`, facing north. Its interaction hint is raised one block above the prior
anchor. The driver checks four blocks of overhead clearance and an empty old
position; the actual lecture capture shows the tabletop and controller clearly.

Ordinary item chapter order is now basics, lectern, then the existing smart-binding
chapter. Smart item order remains basics, binding. Both routes reuse the same
binding storyboard. Exact compiled order is checked independently of the unordered
association sets printed in the report. Binding still depicts the smart block.

Fresh Docker `clean build -Pmod_version=0.3.0-dev` passed in31s with JUnit148 and
shipping checks. The actual Traditional Chinese client passed three full
playback/replays, entrance/rotor checks,21 captures and the real Print-only table UI.

Current candidate SHA-256:
`0330a65757d321563617a942f0b42d65c66341250af3fe04a15e37a268b40964`.
This supersedes the previous entrance hash. No new gameplay server phase or
packaged/player pass is claimed for this teaching-only adjustment.

### Gradual entrance follow-up — 07:54–07:55Z

All three chapters now use native directional fade/slide entrances instead of
immediate section display. Ship A and its rotor enter together; ship B and its
rotor start8 ticks later. The first instruction waits until tick50, after both
entrances settle. Circuit action timings were shifted by20 ticks accordingly.

Fresh Docker `build -Pmod_version=0.3.0-dev` passed in26s with JUnit148 and shipping
checks. The actual Traditional Chinese client passed three full scene/replays and
exact item order, including intermediate/settled fade probes at ticks15/23/45 on
both passes, plus rotor/circuit state and real Print-only table UI checks.

The visual lane now records natural, unseeked opening frames5/15/26/45 for each
chapter in addition to the operation captures:21 screenshots total. Reviewed frames
show an empty stage, models progressively appearing, and settled ships before the
first subtitle. Capture paths end in `<scene>-entrance-<frame>.png`.

Current candidate SHA-256:
`a446c53f54872099567c2c67598ea89f1eaa4e5b95637d737f5425510cabacd0`.
This supersedes the prior chapter-split hash below. The change is client presentation;
no new gameplay server phase or packaged/player acceptance is claimed here.

### Shared-chapter follow-up — 07:41–07:43Z

The owner requested sharing the repeated opening. Current item order is:

- Ordinary isolator: `isolator_basics`, then `isolator_lectern`.
- Smart isolator: the same `isolator_basics`, then `smart_controller_binding`.

The common introduction is defined once. Variant chapters begin with the blue ship
already isolated and contain only their operation steps. Native Ponder ordering
constraints put the shared chapter first. Original ship geometry is generated by
the same source function across chapters.

Fresh Docker `clean build -Pmod_version=0.3.0-dev` passed in34s with JUnit148 and
shipping isolation. The actual Traditional Chinese client passed three full
playback/replays, exact compiled item ordering, visible rotor motion/stop checks,
nine captures and the real Print-only table UI. Lectern and binding screenshots
confirm direct operation starts rather than replaying the opening. English keys
and default titles were checked; no new English render run is claimed here.

Current candidate SHA-256:
`3d7a3a4db603c808a420e13bc2b1fe2bc74fc2532dc93c208f09b3d5eeca5ac3`.
It supersedes the preceding two-story artifact below. This split changes client
teaching only; earlier gameplay and actual Create-only results remain their own
scoped evidence, not new runs of this candidate.

### Preceding two-story revision

This revision supersedes the initial four-story teaching scope below. The owner
selected two already-assembled airships, andesite-casing decks, visible propellers
and short situational captions. Table Ponder, its Java/story registration/NBT/text,
and the table Settings button/pane/actions were removed.

### Current behavior and verification

- A matching-channel lever initially turns both ships' rotors. Placing the isolator
  on blue turns its top red and leaves only blue turning.
- Releasing the lever and using an ordinary handheld drives public orange, not
  private blue. Blue's lectern drives blue; smart binding enables handheld blue
  operation aboard and outside.
- Both receivers are supported by their lamps. All three frequency displays use
  iron ingot/redstone. Visible front rotor sections rotate around their bearing hubs.
  The driver checks rotor-angle change at each control stage and on replay, rather
  than accepting a nominal speed field with no visible motion.
- Table Print is its only action. Calculation is fixed to native mode2 with existing
  BEs protected. Legacy customized jobs cancel without consumption; default-policy
  jobs resume saved progress. Inventory is retained and old top-level settings are
  removed on subsequent saves. Obsolete action IDs1/2 are rejected during active work.

Final `clean build -Pmod_version=0.3.0-dev` passed, including JUnit148 with zero
failures/errors/skips, driver isolation, license inclusion and strict mixins.
Current artifact:
`build/libs/create_fieldwork-neoforge-1.21.1-0.3.0-dev.jar`.

SHA-256: `2b0b5a8a8f876c660a4ff8eb9c59679978c553408c14c07f2317c2105e2d2106`.
The archive contains two Ponder structures and no table story class/resources.

| Executed check | Result |
|---|---|
| Integrated Traditional Chinese client, 07:18–07:19Z | Two stories, full playback/replay,13 captures including real Print-only table UI |
| Integrated English client, 07:19–07:20Z | Two stories, full playback/replay,13 captures including real Print-only table UI |
| Actual Create-only Traditional Chinese client, 07:20Z | Zero Fieldwork story associations, one real table UI capture; no Sable/Aeronautics/Simulated loaded |
| `scribing`, 07:08:26Z | 239 assertions passed |
| Consecutive independent-JVM `scribing-reload`, 07:09:00Z | 26 assertions passed |
| `schematic`, 07:09:31Z | 376 assertions passed |

Main-only verifiers required complete saves and state close. The gameplay checks
preceded final subtitle-only edits; server gameplay classes remained unchanged.
The client opens the real server-backed table menu and checks exactly one Print
button plus39 active slots. Render review covered both rotor assemblies, private
blue/public orange control results and the shortened subtitles. No new network,
binding or physical flight implementation is supplied by the teaching scene.

During development, nominal small-propeller speed/angle checks were insufficient
for its preview rendering. The final scene uses visible independent sail sections
on propeller bearings; test probes verify each section's actual motion/stopped
state. Earlier failed development reports are not counted as passes.

Reproduce client checks with `scripts/verify-ponder-docker.sh`, adding
`-PponderVisualSmoke`, the desired `-PponderLanguage=zh_tw`, and
`-PponderCreateOnly` for the actual base dependency lane. Use
`python3 scripts/generate-ponder-schematics.py --check` for source asset consistency.
Reports/captures remain under the documented build scratch paths.

Player input/pacing, other GUI scales/fonts and packaged installer gates remain
as scoped earlier. No commit, release or publication was performed.

## Ponder teaching development slice — 2026-11-14

Historical initial version; superseded by the two-airship/Print-only revision above.

Implemented on `v0.3.0-dev` above `cf49092`, without changing server gameplay,
dependency pins, strict mixins or the default version. The
[teaching contract](../design/ponder-teaching.md) defines four unique stories:
isolation basics (ordinary + smart items), smart binding, clipboard scribing and
book scribing. Table stories remain available with Create alone.

### Executed client checks

Actual software-rendered client runs used the already-installed
`draconic-insight-tutorial-smoke` Java21/Xvfb image through the non-root wrapper;
no new display packages were installed. Required Create supplied Ponder1.0.82 and
Flywheel1.0.6; Fieldwork embeds no second copy.

| Client run | Unique scenes / full replays | Captures | Result |
|---|---|---|---|
| Integrated, English, 05:57–05:58Z | 4 / 4 | 14 | Passed |
| Actual Create-only, Traditional Chinese, 06:00Z | 2 / 2 | 6 | Passed |
| Integrated, Traditional Chinese, 06:01Z | 4 / 4 | 14 | Passed |

The Create-only mod list actually lacked Sable, Aeronautics and Simulated; it did
not use an activation override. The driver checked exact item/story associations,
nonempty loaded structures, registered palette/properties, English defaults and
Traditional Chinese key completeness, actual storyboard compilation, full
instruction playback and reset/replay. The isolation animation is sampled at
handheld-denied, onboard-lectern-allowed, WORLD-lectern-denied and last-isolator
removal stages, on both play passes. These are assertions about authored teaching
states, not radio simulation.

Inspected English and Traditional Chinese captures show the handheld denial,
onboard lectern success, smart channel hint and table media/partial-list captions
with recognizable models and visible text at the captured GUI scale. This is
sampled visual evidence, not every font, scale, key binding or player's reading
speed. Client runs completed integrated-server saves on exit.

Reproduction (existing Java21/Gradle9.2.1 + Xvfb/Mesa image required; set
`FIELDWORK_PONDER_IMAGE` to another equivalent local image if necessary):

```sh
./scripts/verify-ponder-docker.sh -PponderVisualSmoke
./scripts/verify-ponder-docker.sh -PponderCreateOnly -PponderVisualSmoke -PponderLanguage=zh_tw
./scripts/verify-ponder-docker.sh -PponderVisualSmoke -PponderLanguage=zh_tw
python3 scripts/generate-ponder-schematics.py --check
```

Reports are `build/ponder-smoke-{base,integrated}.json`; captures use
`build/ponder-screens/<mode>-<language>/screenshots/`. The final clean build removes
those scratch outputs; a local capture/report archive was retained separately
during this session. Conclusions and commands here are the durable record.

### Clean build and gameplay regression

`./scripts/gradle-docker.sh clean build -Pmod_version=0.3.0-dev` passed in27s.
JUnit148 passed with zero failures, errors or skips. The shipping check confirmed
driver exclusion, client presentation's optional-API separation, strict mixins,
GPL and retained reference MIT notice. A separate ZIP check found exactly four
Ponder NBTs and no bundled duplicate libraries or smoke-driver classes.

Subsequent main-only verifiers used `-Pmod_version=0.3.0-dev`:

| Phase | Assertions | Report timestamp (UTC) |
|---|---:|---|
| `scribing` | 240 | 06:04:41 |
| `scribing-reload` | 26 | 06:05:15 |
| `network` | 174 | 06:05:48 |
| `binding` | 177 | 06:06:24 |
| `schematic` | 376 | 06:06:57 |

All passed, with verifier-checked complete saves and server-state close. The
scribing pair ran consecutively in independent JVMs with the saved world retained.
The network phase includes real ordinary handheld denial aboard a craft and real
onboard lectern private output; its radio assertions are separate from scene lamp
animation. Existing detached-holder visual retry warnings were observed during
binding; that phase's output assertions and complete save/state-close gates passed.
No unrelated lifecycle implementation was changed to suppress those warnings.

Development artifact:
`build/libs/create_fieldwork-neoforge-1.21.1-0.3.0-dev.jar`

SHA-256: `c348e08026a042108905a91f8bf82d1e56a6c13b619afd114ad4fd42a3162e37`.
The client checks used development output with the unchanged default0.1.0 label;
the final clean-build override labels this local JAR0.3.0-dev. This is not a
packaged-client test of that JAR, an installer pass, or a release/tag/publication.

Remaining: actual item-hover/Ponder-key interaction and reading/pacing acceptance,
other GUI scales/fonts/resource packs, real multiplayer/explosions and table GUI
player checks. No fresh installed-JAR smoke was started: this worktree has no
manually accepted smoke EULA. Prior installed-server evidence below is historical.

### Ponder branch rebase follow-up — 2026-11-14

At the owner's request, `v0.3.0-dev` was rebased onto `main` at `3cf9d01`.
The committed workstation change is now `e056094` (formerly `cf49092`); the
range-diff changes only its README integration with main's dependency guidance.
Uncommitted Ponder work was stashed, restored, and checked: all20 added files
matched the saved blobs, and Ponder Java/resources/build configuration matched
their pre-rebase contents exactly.

A fresh Docker `clean build -Pmod_version=0.3.0-dev` passed in27s, including
JUnit148 (zero failures/errors/skips) and shipping isolation. The new packaged
metadata was parsed and checked: NeoForge21.1.219+, Create6.0.10+, Sable2.0.5+,
Aeronautics/Simulated1.3.2+, and exact Minecraft1.21.1. Build pins remain unchanged.

Current local candidate SHA-256:
`9a7cdbd5a2ee4afe302aee086dd7765d77dc376d06adc11a194d02a41179cdb2`.
This supersedes the pre-rebase artifact hash above. No new client/runtime pass is
claimed for the rebase; unchanged Ponder content retains the earlier scoped
development evidence, with packaged/player gates still pending.

## Earlier implementation and verification history

The current optional-integration revision makes Create the only required gameplay
dependency. A packaged Create-only server containing only NeoForge, Create and
Fieldwork reached `Done`, then console-stopped with complete dimension saves. Its
mod list contained no Sable, Aeronautics or Simulated. With an integration marker,
the same packaged server logged the prominent backup/data-loss warning, reached
`Done`, then console-stopped with complete dimension saves and exit code 0.
Fieldwork's own stable registry identities remain inert, but recovery of content
owned by missing optional mods is not claimed. Packaged Create-only client/offhand
interaction and real asymmetric multiplayer handshakes remain pending.

**Full v0.2 worktree recheck before the latest client hand-swap polish (metadata
still0.1.0, no publication):** JUnit106,
network174, refresh69, movement74, lifecycle23, packed24, schematic347,
binding177, binding-reset57, binding-faults134, controller-index43,
controller-work15 and independent-JVM seed24/reload25 plus
binding-seed30/binding-reload27 all passed. Runtime verifiers
checked complete saves and state close. Current clean-build SHA-256:
`c69b8bb59e098f96027a8d3a8050d7be77cbaa9812d2d88183e382733340886c`.
The same installed JAR reached `Done (0.692s)` at04:59:45Z, reported no withheld
transactions at05:00:09Z, then console-stopped with complete dimension and Sable
sub-level saves at05:00:09Z and exit0. Latest client controller retest remains
pending. See [integrated server evidence](v02-server-binding.md#final-integrated-recheck--2026-11-09)
for times, reproduction and limits. This does not replace historical hashes below
or establish every player check of later client builds. Final integration review
and detailed [client matrix](schematic-client-v02.md#player-matrix--scoped-feedback-and-remaining-checks)
remain partial; the later Iris/ghost follow-up has a scoped owner-reported pass.

The 2026-11-11 right-hand→offhand transform-preservation change then passed a
clean build and schematic348 with complete save/state close. The follow-up forces
the boundary sync even when Create's periodic-sync cooldown is zero. Its JAR
SHA-256 is
`366cf41a1a8b5601bccd83c9553b18df5d16b891215088eb3e51ad9dccd862f8`.
That focused rerun does not claim the full matrix or a player hand-swap retest for
this later hash.

The subsequent projected-block icon/name HUD prototype passed `build`, JUnit
(including six new ray-selection tests), shipping isolation and schematic348 on
2026-11-11; all dimensions were saved at `15:38:26Z` and the verifier confirmed
state close. Candidate JAR SHA-256:
`ddfbb715ad5a919b7e0e923637003195d244b9e266bfe2b63921a67ce99d5f2b`.
The existing schematic phase is regression evidence, not execution of the client
HUD. Icon rendering, crosshair alignment, transformed previews and GUI/Iris
acceptance for this addition remain pending; see the
[prototype boundaries](schematic-client-v02.md#projected-block-identification-prototype-2026-11-11).

This recheck followed a behavior-preserving feature-package reorganization.
`FieldworkServerState` remains the logical-server composition root; controller
validation/index/input/reconciliation/safety work, transition capture and
postconditions, and Create/Simulated refresh passes are package-private
collaborators behind the existing façades. Strict mixin count/cardinality stayed
25 common plus six client entries. Dedicated-server schematic acceptance proves
common mixin loading and client-array server safety, not client transformation.

The final lectern correction keeps Create's completed native lectern assignment
when the subsequent exact wireless refresh throws a `RuntimeException` or
`Error`, and retains that refresh scope for retry. The binding phase injects both failures,
checks that the native lectern identity remains coherent and that retry withdraws
the actual private output to0. Failure inside Create's native assignment still
rolls identity/channel/pending state back and rethrows.

The latest follow-up also removes Simulated indexes on chunk unload, clears player
session state on logout, compacts revoked loaded-BE grants without deleting global
revocation history, memoizes client comparability per tick and removes redundant
controller/binding snapshots. Direct acceptance covers each lifecycle/capacity
change. This is not an FPS/MSPT or measured speedup claim.

Normal container removal keeps the old craft/position/controller footprint under
barrier through withdrawal and publication. Detached serialized markers are not
validated against unstable live plot block states; active UUID absence is the
removal postcondition. Incomplete removal or exceptions retain quarantine. This
does not expand D01 into recovery of already-lost serialized content.

**Player-test candidate preparation/delivery is complete; full client/release acceptance is not.** Main acceptance excludes `fieldwork_probe`. The `src/tools/acceptance/` source set supplies fixtures, faults and counters, not scope/registry answers. Historical train95 and other prototype counts are not evidence for this implementation.

The logic revision's full regression recorded JUnit85, network148, refresh69, lifecycle23, packed24 and independent-JVM seed24/reload25, with complete save/state close checked per phase. Its historical `0.1.0-dev` hash is `765e89e884d8118369825b084ae4e3acfd6048266e39b4ab86e0947dca012266`; see [scoped refresh](scoped-refresh.md).

The subsequent texture-only candidate (`c6536ce872e8acf97b1253f6304c09c7a1fa7b305ef1afb9912077477381ab4a`) retained identical bytes for all 58 Java classes and repeated clean build/JUnit85/network148/installer-save checks. See [texture integration](placeholder-textures.md). Those hashes do **not** identify `0.1.0` after version preparation. That preparation passed clean build, 85 JUnit tests and installed texture/model checks; it did not newly rerun every historical runtime phase.

The later local0.1.0 worktree build adds receiver-limited private-controller position updates. It newly passed JUnit85, network148, refresh69, movement81, lifecycle23, packed24 and independent-JVM seed24/reload25, each with complete save/state close. Its installer also reached ready and console-save/stop exit0. Hash `a7769b40ca8a7f1bee15a6c21929f724e1748eb009e614ab34d312c6408e0000` identifies this build, not the earlier tag's artifact; see [controller movement evidence](controller-movement-refresh.md). No new player rendering/multiplayer/performance claim is made.

## NeoForge 21.1.228 verification — 2026-11-13

Following the range declaration below, the owner requested actual21.1.228
verification, not just compilation or a metadata allowance. Workstation sources
were separated onto the real `v0.3.0-dev` branch; main remains based on the
`v0.2.2` source commit `9ae4ba4` with only metadata/range documentation changes.

In a disposable pure-fix export,25 supplemental toolchain artifacts were resolved
as data and verified against publisher SHA-256/SHA-512 values before compiling
or launching them. The existing trusted checksums were not changed; the main
verification file, smoke lock, normal21.1.257 compile pin and source/index state
were retained. The separate build/server commands ran with strict verification,
not a disabled-verification switch. See [method and limits](neoforge-runtime-range.md).

Newly executed21.1.228 checks:

| Check | Result | Evidence boundary |
|---|---|---|
| `clean build -Pneo_version=21.1.228 -Pmod_version=0.2.2` | JUnit **124**, zero failures/errors/skips; shipping/license/strict-mixin checks passed | Actual228 compilation and tests, not a257-only build |
| `verifyFieldworkAcceptance -PacceptancePhase=schematic -Pneo_version=21.1.228 -Pmod_version=0.2.2` | **376** assertions at `2026-11-13T18:05:14.285804982Z`; complete saves `18:05:19Z`, state close verified | Integrated real server/native schematic and source-scope paths; not GUI rendering |
| `verifyFieldworkAcceptance -PacceptancePhase=network -Pneo_version=21.1.228 -Pmod_version=0.2.2` | **174** assertions at `18:05:49.846697364Z`; final complete saves `18:05:53Z`, state close verified | Integrated isolation/controller/train/native network cases with expected acceptance faults |

Both server mod lists explicitly report **NeoForge21.1.228**, Create6.0.10,
Sable2.0.5, Aeronautics/Simulated1.3.2 and Fieldwork0.2.2. They reached
`Done` before the checks and cleanly saved/stopped. Expected injected receiver,
publication and visual-sync failures in the network phase are checked controls,
not unexamined runtime failures.

All **145 production class bytes** match the257-built pure-fix range reference
`7e32ceb9ded3b28f4ef69bb9c9ebcd80acc1709d2eb5c3b6183223f248a2c50f`.
The228 test artifact has embedded version0.2.2 and the selected NeoForge
`[21.1.219,)` range, and contains no workstation or non-shipping driver content:

```text
build/libs/create_fieldwork-neoforge-1.21.1-0.2.2.jar
70bf83ccd1f0aa82eaa79b0630afc7c2c1540ad109793eceeea03b041525053d
```

This establishes scoped integrated228 compile/server evidence for the same
production bytecode. It does not establish219, every intermediate/future version,
GUI/Iris/shader rendering, real remote multiplayer, full acceptance-phase coverage
or an installed-JAR smoke. It does not republish the existing0.2.2 release.
No compatibility Java change or orchestrator commit/push was performed.

## NeoForge runtime-range follow-up — 2026-11-13

Fieldwork's NeoForge load range follows required Create6.0.10 metadata:
`[21.1.219,)`, rather than exact `[21.1.257]`. The compile pin and normal smoke/
dependency-verification inputs remain21.1.257; other constraints and strict
mixins are unchanged. Pinned Sable/Aeronautics separately require21.1.228.
See [range rationale and limits](neoforge-runtime-range.md).

An isolated export of committed `9ae4ba4` plus the metadata change newly passed
the pinned21.1.257 clean build with **JUnit124**, zero failures/errors/skips,
and shipping/license/strict-mixin checks. Its schematic phase passed **376**
assertions at `2026-11-13T17:26:54.138347831Z`, complete saves at `17:26:59Z`
and verifier-checked state close. This is not a219 or228 runtime pass.

Only `META-INF/neoforge.mods.toml` differs from the preceding pure-fix comment
candidate `a428bc168a9e239386101de4a8613c658a26229df795e7e5dce0844da680695a`;
parsed metadata differs only in the NeoForge range. All class/resource/license/
mixin bytes are unchanged and no workstation content is included.

```text
build/libs/create_fieldwork-neoforge-1.21.1-0.2.1.jar
7e32ceb9ded3b28f4ef69bb9c9ebcd80acc1709d2eb5c3b6183223f248a2c50f
```

The219 attempt stopped before compilation in `createMinecraftArtifacts` because
strict verification lacks the alternative userdev/module inputs. Their cached
bytes match official NeoForge SHA-256 values, but the older toolchain is not
fully audited; no pins were added or checks disabled. No minimum-version server/
client test, full new server matrix, installer run or publication was completed
for this earlier range candidate.

## Fix-only 0.2.1 preparation — 2026-11-13

The owner requested isolating the accepted Position and contact-flicker fixes
before publishing 0.2.1. The selected index is based on `d94afd3` (also the
`v0.2.0` source commit) and includes only the four production fix files, two
focused unit-test files, common schematic acceptance additions and three repair
documents. Unfinished workstation registrations, menus, assets, recipes, tooling
and build changes are excluded and remain uncommitted in the original worktree.
No default-version change is needed: Release takes `release_version=0.2.1` and
builds with `-Pmod_version=0.2.1`.

The selected index was exported to a disposable verification directory, without
stashing or modifying feature files. Through the project's pinned Java21/Gradle9.2.1
Docker image, that isolated source ran these Gradle tasks:

```sh
gradle --no-daemon clean build -Pmod_version=0.2.1
gradle --no-daemon verifyFieldworkAcceptance -PacceptancePhase=schematic -Pmod_version=0.2.1
gradle --no-daemon verifyFieldworkAcceptance -PacceptancePhase=network -Pmod_version=0.2.1
```

- Clean build passed **JUnit124**, zero failures/errors/skips; strict shipping
  isolation, license and mixin-configuration checks passed. The larger counts in
  the earlier worktree records below do not describe this fix-only snapshot.
- `schematic` **376** passed at `2026-11-13T05:11:28.192276983Z`, complete saves
  at `05:11:33Z`; `network` **174** passed at `05:12:04.077095101Z`, final complete
  saves at `05:12:08Z`. Both verifiers checked server-owned state close.
- The shipping archive contains neither new workstation classes/assets nor its
  registration identity, and excludes all non-shipping drivers. Embedded mod
  metadata is exactly `0.2.1`. All 23 schematic input/client/client-mixin class bytes
  are identical to the owner-passed `a4c01956` artifact, including crosshair block
  name/icon presentation and both fixes. This is binary equivalence, not a new
  player or GPU test.
- Original working files were hash-checked for preservation except this deliberate
  evidence update; the original player-test JAR is unchanged. After recording the
  results, only documentation differs from the tested index snapshot's sources.

Isolated fix-only artifact:

```text
build/libs/create_fieldwork-neoforge-1.21.1-0.2.1.jar
c7faa8790f61d39ddbf7195091fe9257403ae5546bd1f84b228b4612e488cfae
```

This is local preparation, not a published release; no tag, push or hosted release
workflow was performed. Earlier player confirmations
below apply to the same fix/HUD class bytes, not a separately observed runtime
hash for this new archive. No new full server matrix or installer smoke is claimed.

## Offhand contact-depth candidate — 2026-11-13

Following the owner's confirmation of the Position coordinate repair below, this
candidate changes only ordinary offhand projection layering to address the
separate contact-face flicker report (Iris installed, no shader pack). Coplanar
depth conflict is a hypothesis, not an independently reproduced diagnosis.

One stable custom RenderType retains native entity-translucent shader, block
atlas, format, batching/sorting, alpha and depth/output/outline state, adding only
VIEW_OFFSET_Z_LAYERING. Its native model-view push/scale/apply and pop/apply run
at actual batch draws, including implicit buffer-switch flushes. It does not
change stored coordinates, native transformation, Position state, material
calculation, caches, mainhand or custom BE render types. A slight render-space
scale can affect silhouettes/nearby occlusion; those detailed cases remain
unrecorded despite the symptom-specific owner pass below. See the
[client boundaries/player checks](schematic-client-v02.md#contact-face-flicker-report--2026-11-13)
and [unchanged hook scope](main-mixin-audit.md#offhand-contact-depth-follow-up-2026-11-13).

Newly executed checks:

- `./scripts/gradle-docker.sh clean build`: **JUnit148**, zero failures/errors/skips;
  shipping isolation, licenses and strict mixin configuration passed. Five new
  ASM tests check exact pinned render states, defaults, setup/clear, singleton/
  passthrough and Catnip phase/type forwarding without client/GL initialization.
  Existing alpha/vertex tests are unchanged and pass.
- `./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=schematic`:
  **376 assertions** at `2026-11-13T04:50:18.838064491Z`, complete dimension saves
  at `04:50:24Z`, state close checked by the verifier. This is common/native
  regression and dedicated-server safety evidence, not a render execution test.
- Uncompressed shipping-entry comparison against captured Position baseline
  `af78820c97b52033f41e829ec9a8453c7a8ea24791e4450eda85023fce38a640`
  found exactly two differences: `OffhandProjectionBuffer.class` and the new
  `OffhandProjectionRenderType.class`. All other class bytes, Position repair,
  scribing behavior, resources, metadata, mixin configs and license entries remain
  identical. Documentation links and whitespace checks passed.

Earlier full-worktree player-test candidate (metadata `0.1.0`, not the fix-only
`0.2.1` artifact above):

```text
build/libs/create_fieldwork-neoforge-1.21.1-0.1.0.jar
a4c0195644a63bbd4ee505e0cf8097c60c7bb7dde4b66a6d798c4f9ed7f83e10
```

After this candidate was supplied, the owner confirmed that flicker disappeared
and explicitly reported testing **without and with a shader pack**. Record this
as a **player-reported pass for the reported contact-face flicker in both tested
configurations**. The runtime hash was not independently captured; exact Iris and
shader-pack names/versions and individual wall/occlusion/silhouette, first/third
person, mirror and mainhand/custom BE results were not reported. This is not
compatibility evidence for arbitrary shader packs or a no-Iris baseline.

No agent-executed client launch or GPU-state validation, new installer smoke or
full server matrix was performed. This feedback-only update checks documentation
and existing artifact consistency; it does not rerun builds or runtime tests.

## Native Position state candidate — 2026-11-13

The owner reports intermittent immediate one-block Position shifts with an offhand
schematic and Iris installed without a shader pack. Exact Iris version and
agent-controlled client reproduction remain unestablished. Pinned Create bytecode
exposes a concrete
Fieldwork invalidation defect: native Position writes deployed/anchor on the active
ItemStack, which the next full-stack selection comparison could mistake for a new
schematic and reload settings before its pending native sync.

The candidate acknowledges only that successful synchronous native DeployTool
mutation, with unchanged world/player/slot/stack/prior-snapshot identity, an
accepted pre-action snapshot, no other component changes, and agreement with the
native raw target/deployed state. It leaves coordinate math, transformation,
rotation/mirror, material calculation, controller priority and rendering unchanged.
See the [exact hook audit](main-mixin-audit.md#native-position-acknowledgement-2026-11-13)
and [client report/retest](schematic-client-v02.md#position-mode-one-block-shift-report--2026-11-13).

Newly executed checks:

- `./scripts/gradle-docker.sh clean build`: JUnit **143**, no failures or skips;
  shipping isolation, license and strict-mixin configuration checks passed.
- `./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=schematic`:
  **376 assertions** at `2026-11-13T04:13:40.450521607Z`, complete dimension saves
  at `04:13:46Z`, state close checked by the verifier. The 28 new checks exercise
  common native ItemStack acknowledgement/rejection policy; the existing native
  sync, transforms, comparison and craft exclusions remain regression coverage.
- Three new ASM tests inspect the pinned native tool invocation, component-write/
  transform-call ordering and raw target storage without initializing the client.
  The final clean build adds only the third test relative to the runtime run;
  production and acceptance classes are unchanged between those checks.

Position-only local candidate (before the contact-depth follow-up above;
metadata remains `0.1.0`, no publication):

```text
build/libs/create_fieldwork-neoforge-1.21.1-0.1.0.jar
af78820c97b52033f41e829ec9a8453c7a8ea24791e4450eda85023fce38a640
```

After this candidate was supplied, the owner confirmed that the coordinate issue
is fixed. Record this as a **player-reported pass for the reported Position
symptom**. The tested runtime hash was not independently captured, and individual
rotation/mirror/hand/swap or synchronized-deployment cases were not reported.
No agent-executed client wrapper/mixin validation, new installer smoke or full
server matrix is claimed. This feedback-only update reruns documentation/artifact
consistency checks, not builds or runtime tests. At this Position-only delivery,
contact-face flicker remained unresolved; its subsequent correction and owner
shader-on/shader-off pass are recorded in the contact-depth section above. This
Position-only candidate intentionally includes no render change. The prior scribing
behavior/runtime evidence below is historical baseline, not newly executed checks
on this Position candidate.

## Schematic scribing table development slice — 2026-11-12

This unpublished worktree slice implements the
[schematic scribing table contract](../design/schematic-scribing-table.md) using
the owner-approved original C-01 finish and vertical timed-scribing screen. Default metadata remains `0.1.0`;
planned 0.3.0 feature work is not a new release or version/publication action.

Scribing-only clean-build SHA-256 (before the Position candidate above):
`fa6c06cc1aa0f5d659533ba0052708124be46de2cb1203590875304be04dc6b5`.
This hash has not received a new installer smoke or agent-controlled client test.
The owner-reported material acceptance is recorded below.

The last scribing-only follow-up shortens the empty-media tooltip to `Book / Clipboard`
and its Traditional Chinese equivalent. A fresh clean build passed JUnit140;
archive-entry comparison against the preceding vertical/timed candidate
`f3bad6a21070e8474700241a505334faefeb70c61c6c4bd59befc5ae704f0332`
found only the two locale JSON entries changed. All production class bytes,
settings/job behavior, assets and Print overwrite warnings are identical. Settings
and calculation policy were deliberately left unchanged. Runtime phases were not
newly rerun for this copy-only follow-up; the matrix below records that preceding
behavioral candidate.

| Check | Vertical/timed runtime baseline | Prior A5 screen |
|---|---|---|
| `clean build` / JUnit | 140 tests; no failures, errors or skips | 136 tests |
| `scribing` | 240 assertions | 166 assertions |
| Consecutive independent-JVM `scribing-reload -PacceptanceKeepWorld` | 26 assertions, including in-flight job | 13 assertions |
| `schematic` regression | 348 assertions | 348 assertions |
| `network` regression | 174 assertions | 174 assertions |

The prior A5 client candidate was
`ff3d0bfae0e1c75ca64b497fdd3cada89dd1352eed81d1f718a38e2eedc580c4`.

The previous C-01 material candidate was
`e946bdc5f3aa659d741b21094da91979ced5713a6ca6cecba02091067c6b712e`.

The earlier functional baseline was
`f7f293f41e0cfa9213eead1faac9d0d393da6a8083c7107e16efa2d5cf75859a`.
The C-01 follow-up promotes the selected lighter 16×16 wood core, golden-sheet
fittings and plain square corner nails, retaining the iron legs. Its two golden
sheet recipe inputs are accepted by actual crafting while the former brass
inputs were rejected. At that material-only revision, decoded production PNGs
matched the accepted drafts, and all six unaffected textures, model geometry,
production Java sources and packaged class bytes remained identical to the
functional baseline. Material names
and authoring labels changed from brass to gold. Canonical preview regeneration
is deterministic and reads the newly shipped resources, not private overrides.

The owner reported successful item spawning before these material refinements;
the exact earlier client artifact/context was not independently confirmed. The
selected preview was visually approved. After delivery, the owner explicitly
reported that the **new materials passed acceptance** and requested a UI redesign.
Record this as an owner-reported material-appearance pass for the delivered C-01
candidate, not an independently captured client hash/log or a pass for menu
usability, multiplayer, other lighting/resource-pack cases or Ponder.

Every listed runtime verifier checked the requested phase, assertion result,
complete dimension saves and logical-server state close. The broader historical
isolation/binding lifecycle matrix was not newly rerun for this additive feature.

### Historical A5 UI implementation evidence

The A5 revision implemented a 232×246 iron/wood/paper screen, thin ruled-paper
buttons and local settings pane; the current
[UI contract](../design/schematic-scribing-table-ui.md) supersedes its geometry and timing.
The background is an original text/icon-free 256×256 RGBA texture. Deterministic
regeneration and comparison checked 40,543 static skin pixels against the approved
design, excluding runtime text/items/status/buttons and transparent exterior.
Native container rendering supplies ItemStack/component models, counts, hover and
tooltips; no dependency sprites or custom fonts are shipped.

New tests cover immutable shared geometry, all 39 slot coordinates, disjoint wells,
settings-panel coverage, transparent/blank resources, translations, variable
Latin/Chinese/emoji width-policy metrics and preservation of styled prefixes.
Production uses actual client `Font.width`/component-aware prefix splitting and
native visual ordering, not those injected test metrics. Paper buttons keep
native scrolling text/narration/input. Tooltips are cached until their displayed
settings change.

The scribing phase now additionally checks every relocated production slot,
presentation-only hide/restore of schematic slot 0, actual native QUICK_MOVE
packets for both inputs, printing, output retrieval and return of remaining
inputs without duplication. Native action IDs and server validation are unchanged.
The original C-01 materials/recipe and BE/checklist policy sources remain unchanged;
unrelated production class bytes were compared with the captured functional
baseline, while Screen/Menu changes and the new UI helpers are intentional.

Read-only review found no server/security blocker. Native inactive-slot gates for
rendering, hover and mouse lookup were checked against the pinned client bytecode;
cached hover is cleared on pane changes. This is static seam evidence, not an
executed client interaction test. No actual client was launched: host Xvfb alone
is insufficient because the standard Docker image lacks the required X11/OpenGL
graphics libraries/tooling. No dependencies were installed for a graphics claim.
Actual alpha appearance, en/zh font layout, focus/narration, tooltip delay, drag
behavior, GUI scales and resource packs still need the player pass below.

The owner's subsequent client screenshots reported three concrete follow-ups:
missing empty-slot guide icons, the schematic caption touching its locator/border,
and dark button text with an unwanted shadow/doubled look. Those were not fixed
by the automated A5 pass. The owner then selected a model-aligned larger left
blueprint/right scribing layout and top-to-bottom medium/progress/output.
The current revision implements those changes; the screenshots are scoped defect
reports, not a full acceptance pass for this new JAR.

### Vertical timed-scribing revision — 2026-11-13

The current 232×254 screen has 128-pixel blueprint paper and a 76-pixel right card.
Only empty active input slots have faint runtime-native model guides; output has
no guide or Media/Output label. Explicit no-shadow native-font button text replaces
the old shadowed renderer; ellipsis/full tooltips retain long-label information.
Caption geometry now has nine pixels from locator to label rectangle and eight
before the sheet edge. Actual ghost opacity/depth and player-font appearance still
need client retesting.

The server ticker starts at elapsed0 and completes on active tick21. No medium is
consumed before successful native generation/commit. Repeat start cannot reset
work. Tests cover exact counts/components/options, no-change notifications,
removal/transfer, same-name file replacement/deletion and target-world changes at
completion. Callback/fault tooling exercises pre-generation cancellation plus
restore/nested calls, an exception inside the native-work try path, post-generation
output replacement, RuntimeException failure and Error cancellation/rethrow.
Job identity loss takes precedence over the generated result/status.

The clean-save pair leaves an actual job at elapsed10, starts an independent JVM,
verifies unchanged inputs/output and exact progress10, then completes once after
the remaining11 loaded ticks with no wall-clock catch-up. Malformed/elapsed21/
option/snapshot/output-mismatched NBT fails closed without consumption. The fixture
observes actual BE progress, not an assumption that newly forced chunks immediately
become ticking: its first attempt exposed that global-tick/active-tick distinction
and was corrected without changing the production21-tick boundary.

Read-only review found no remaining transactional blocker conditional on this
successful persistence evidence and updated contracts. The new job/helper and UI
are the intended code changes; C-01 materials, recipe, placement policy and
unrelated isolation/controller classes remain unchanged. This is ordinary
in-memory/clean-save transaction evidence, not cross-chunk crash-atomic durability
or detection of unnotified transient stack changes restored before observation.

The scribing phase uses actual uploaded schematic files, native cannon/checklist
serialization and production main, not a fixture-supplied materials answer. It
covers all mirror/rotation/replacement-mode combinations, already-built blocks,
existing-BE options, native entity requirements without target entity spawning,
adjacent extractable availability without material consumption, partial/unloaded
targets without force-loading, invalid deployment/media/files, same-item filename
replacement and deletion, actual shaped crafting, model flags/open collision
space, inventory drops, native server menu opening and vanilla button handling,
reach/spectator/menu identity rejection, medium consumption, output occupancy,
repeat-start protection and three-slot/settings/job persistence across JVMs.

The first implementation cached a successful file by item components; review
identified same-name file replacement/deletion as a stale-output hazard. Current
production loads a fresh printer only at the21-tick job's completion, and the
replacement/deletion controls pass. A stale success status after extraction was
also corrected. The initial asynchronous fixture needed its table/target chunks
kept loaded; those tickets are fixture-only, not production loading. The headless
menu test uses NeoForge's `configureMockConnection` to support outbound advanced
menu payloads; this does not simulate a real client handshake. The regression tab
assertion now expects the new desk alongside both existing isolators.

Archive inspection confirmed required common/client classes and exact assets,
GPL inclusion, the adapted Create policy's MIT notice, no upstream Create PNGs,
no art/acceptance tools, and no optional API/client-type references in the new
common table classes. Source review approved the corrected authority/transaction
path. These are resource/server checks, not client acceptance.

Beyond that reported appearance check, still pending are the full client
orientation/lighting/resource-pack matrix, localized screen/button/
slot/tooltip usability, shift-click and recipe-unlock UI, collision feel, actual
multiplayer interaction, resource-pack behavior, explosions, size/stress limits
and Ponder scenes. Adjacent shared-wrapper counting and synchronous/per-table
job-cost boundaries are explicit in the gameplay contract; no aggregate abuse or
measured performance claim is made.

## Player observations: single-player, 2026-11-07

These reports preceded the scoped-refresh revision. The installed hash/controller type was not independently confirmed, and no agent-executed log/screenshot evidence accompanied them:

- Two craft built from the same blueprint/frequencies lifted together before isolators; after placement, the owner reported independent operation.
- With an existing WORLD lever-powered source held at15, removing the isolator immediately made the craft take off. This supports restoration of existing WORLD input without toggling the lever again.
- Follow-up tests were reported as looking correct: replacing the isolator blocked existing WORLD15; save/exit/reentry retained isolation and internal control; with two markers, removing one kept isolation and removing the last restored WORLD input.

These support the observed single-player core flow. They do not establish every controller path, dedicated-server restart, multiplayer, explosion handling, performance, or a player retest of later hashes.

## Dedicated creative-tab follow-up: 2026-11-07

The earlier release exposed the isolator through the vanilla Redstone tab but did not register a dedicated Fieldwork tab. The follow-up registers `create_fieldwork:main`, titled **Create: Fieldwork** in both language resources, with the isolator icon and item. The vanilla Redstone entry remains available.

`./scripts/gradle-docker.sh clean build` passed with 85 JUnit tests. The main-only `network` phase passed **152 assertions** with complete saving/state close, including four new checks: actual creative-tab registry identity, icon, visible contents for a non-operator and creative-search contents. Contents are built through the real NeoForge tab-build event, not a test-only item list. Scratch evidence: `run-fieldwork-acceptance/result-network.json` and `state-closed.txt`.

This follow-up is a local build until separately committed/published; the earlier hosted `v0.1.0` artifact does not include it. Actual client tab layout, icon rendering and localized title display still need visual confirmation.

## Pinned environment

Minecraft 1.21.1 / NeoForge 21.1.257 / Create 6.0.10 / Sable 2.0.5 / Aeronautics bundled 1.3.2 / Java 21. Every Gradle verification/extraction checks the three external mod hashes against [`smoke/artifacts.lock`](../../smoke/artifacts.lock).

## Reproduction: main-only automation

```sh
./scripts/gradle-docker.sh clean build
./scripts/gradle-docker.sh verifyFieldworkAcceptance
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=network
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=refresh
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=movement
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=lifecycle
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=split
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=packed
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=schematic
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=s0
# Consecutive independent JVMs; no world-resetting phase between these
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=scribing
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=scribing-reload -PacceptanceKeepWorld
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=binding
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=binding-reset
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=controller-index
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=controller-work
# Consecutive independent JVMs; do not run a world-resetting phase between them
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=seed
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=reload -PacceptanceKeepWorld
# Consecutive independent JVMs; do not run a world-resetting phase between them
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=binding-seed
./scripts/gradle-docker.sh verifyFieldworkAcceptance -PacceptancePhase=binding-reload -PacceptanceKeepWorld
```

Scratch directory: `run-fieldwork-acceptance/`, separate from smoke. Runs reset `acceptance-world` unless explicitly preserved; reload refuses without `-PacceptanceKeepWorld`. Drivers are absent from shipping JARs/ordinary runs. The verifier requires matching phase/status, complete saving and `state-closed.txt`; exit code alone is insufficient. Results are also saved as `result-<phase>.json`; scratch/logs can be overwritten.

| Layer/phase | Recorded result | Evidence and limits |
|---|---|---|
| JUnit | 106, zero failures/errors/skips | `build/test-results/test/`; pure policy/state/index/client helpers; not game behavior |
| core | 8 assertions | `.audit/registry-main-acceptance-first.log`; real MinecraftServer holder, stop/close, research excluded |
| network | 174 assertions, saved/closed | `run-fieldwork-acceptance/result-network.json`; integrated network, train, recipe and controller boundaries |
| refresh | 69 assertions, saved/closed | `.audit/scoped-refresh-release-counters.log`; unrelated bucket/dimension zero updates, fast-path faults/nesting, cross-dimension provenance, candidate/reentry/fallback |
| lifecycle | 23 assertions, saved/closed | `.audit/scoped-refresh-release-lifecycle.log`; real holding load, duplicate load, observer fault, partial deletion, retry, heatmap split, disassembly |
| packed | 24 assertions, saved/closed | `.audit/scoped-refresh-release-packed.log`; real serializer with synthetic keepPacked flags, unregistered WORLD/private windows; not a claim about natural packed-state frequency |
| seed/reload | 24/25 assertions, each saved/closed | `.audit/scoped-refresh-release-{seed,reload}.log`; two craft, each ≥3 plot chunks, two markers, saved UUIDs, startup reconstruction; after ticks A internal15/B internal0/WORLD0 |
| movement / controller index / controller work | 74 / 43 / 15, saved/closed | zero movement/teleport Fieldwork work, targeted indexes/retries, 200-post safety cadence and native TTL removal |
| binding / reset / faults | 177 / 57 / 134, saved/closed | ordinary/managed routing, real result extraction, named quarantine/repair |
| binding seed/reload | 30/27, each saved/closed | consecutive independent JVMs; force-load, revocation tombstone, unloaded reset and authority reconstruction |
| schematic | 348, saved/closed | native headless schematic regressions including pre-swap transform preservation; not a GUI/player rendering pass |

An earlier integration review found a P1 post-publication barrier-release ordering issue. It was fixed and the follow-up gate passed. The remediation regression is preserved in `.audit/main-phase2-remediation-{build,network,lifecycle,packed,seed,reload}.log`: JUnit82 and phase136/23/24/24/25, each checked independently. Do not combine counts across revisions/phases into a single acceptance claim.

## Network phase coverage

- Actual main markers/assembly: internal15, legal external7 versus forbidden15, WORLD→PRIVATE denial, marker0↔1/2→1 and synchronous Create/Simulated refresh before return.
- Per-receiver range: receiver8 gets in-range7, receiver20 may receive its own in-range15. Cold refresh cannot spread another receiver's aggregate. Hot wrappers call Sable's upstream operation once.
- A receiver write failure propagates instead of being swallowed by the callback; the affected scope claim remains PENDING (fail-closed), and a failed craft does not globally freeze a known unrelated frequency.
- A failed visual synchronization is queued for cold retry and never breaks committed radio state: PRIVATE remains committed, a private source is never left publicly authorized, and unrelated WORLD output is unaffected.
- Real ServerPlayer/vanilla listener with only outbound transport stubbed: accepted plot, rotation-only, too-fast rejected WORLD movement, airborne gap, teleport-ack/private rejected proposal, actual supported WORLD departure, rotated craft, Nether round trip, disconnect and same-UUID new session.
- Real controller packet/ManualFrequencyEntry: world range coordinates retained; handheld/lectern same-craft control; WORLD operator does not turn private lectern input public; release/30-tick timeout; final-marker removal restores upstream disconnect semantics; fresh session input rebinds and refreshes reused entries.
- Fixed-WORLD train adapter: PRIVATE-only high/low, PENDING-only, WORLD-positive precedence, scope/session cache, root expansion, last-member early return without power-version change, cross-dimension/no-range, other global caller unchanged and Low waiting for an unregistered WORLD source.
- Real recipe matching/missing-ingredient rejection/output1, unlock advancement loading, loot1, tool tags, BE registration, WORLD ACTIVE normalization and no ordinary redstone output.

### Fixture/integration failures retained for context

- Initial Simulated15 expectation failed because the source was behind the directional receiver. Moving both sources to the correct side fixed the fixture; direction checks were retained. A server-owned Simulated position index avoids assuming every receiver is in a Create bucket.
- An early callback fixture used a custom non-LinkBehaviour as its own anchor; upstream does not update its own field. A real WORLD source became the nested anchor, observing another receiver.
- The private lectern's WORLD operator initially exceeded Create's approximately1.8-block reach. The fixture moved to real support beside the projected lectern.
- A same-UUID new session reused an endpoint without refresh because upstream `updatePosition` does not recompute. Main now retains the old published scope until post-position reconciliation; the regression passes.

## Historical installer artifacts

### Initial production candidate: 2026-11-06

- File: `build/libs/create_fieldwork-neoforge-1.21.1-0.1.0-dev.jar`.
- SHA-256: `aa67eebec9c0f5c3ab1819cf9540250650314a2a8e60021608ef254eb8824077`, matching `.smoke/server/mods/create_fieldwork.jar` in that run. Only metadata's development-candidate wording changed before final verification; behavior matched remediation regression.
- Real NeoForge installer, Java21 JRE, lock-verified external mods; `mods/` held only those three + Fieldwork. No research/acceptance/fault/JUnit classes in the JAR.
- `18:25:20Z` ready: `.audit/candidate-final-launch.log`; no observed required-mixin or recipe/advancement loading failure.
- Console `fieldwork status` showed no tokens. A real isolator placed with ACTIVE=true normalized to false in WORLD and printed `FIELDWORK_FINAL_WORLD_INACTIVE_OK`; test block removed afterward.
- `18:26:04Z` console `stop`: all dimensions saved, exited/exit0/OOMfalse, `.audit/candidate-final-console-stop.log`.
- First non-TTY attach did not deliver input; PTY attach succeeded. SIGTERM was not used as save evidence.
- Archive checked main classes, strict mixins, assets/lang/models/data/recipe/loot/tags/advancement and absence of test drivers. [Mixin audit](main-mixin-audit.md) records installed transformations.
- Raw hash/inspect: `.audit/candidate-final-artifacts.log`; archive listing: `.audit/candidate-final-archive.log`. These are separate from launch logs.
- Research profile was changed to exclude main; baseline71 passed with `mainImplementationLoaded=false`. Rebuilding after that run-configuration change retained the main JAR hash.

The delivery review passed for “ready for player testing,” not full release acceptance. Missing raw hash/inspect evidence noted during review was subsequently saved in the files above. Later scoped/texture installer evidence has its own hashes and pages.

## Required boundaries

- **D02:** private train consumers deferred; every train condition reads public WORLD only, without Train ownership resolution.
- **D01:** stronger recovery of upstream-lost marker/data is deferred; normal membership state is not persisted. Runtime uncertainty still fail-closes the affected claim (PENDING).
- A detached serialized craft is not checked through live plot block state. Its old footprint's claim remains fail-closed (PENDING) and removal publishes only after the active UUID is absent; this is lifecycle validation, not D01 data recovery.
- **OUTPUT_UNCONFIRMED:** callback failures are not circuit rollback. Some receivers may already have observed authorized results; do not claim all outputs are zero.
- `/fieldwork status` requires permission2 and reports the verified-membership entry count, begun state and visual backlog. The manual `/fieldwork repair` command was removed with the eager transaction layer; recovery is event-driven re-derivation, not a token-based repair.
- Active loads/incomplete publications with unknown frequency are conservatively pending. Confirmed WORLD-positive can still complete High. Queries do not scan craft blocks; enumeration is cold-path work.
- **Liveness limit:** long-lived unregistered WORLD transmitters of unknown frequency can defer other Low queries until registration/removal/unload. Known-frequency failure isolation is tested; precise indexing for unknown frequencies is not claimed.
- Arbitrary third-party endpoints with false `isAlive=true`, wrong coordinates or perpetually unstable callbacks are not verified.

## Outstanding player acceptance

1. Creative entry, English/Traditional Chinese names/tooltips, item/block rendering and gold/red ACTIVE synchronization.
2. Real workbench `OBO/ELE/BPB` crafting, obtaining a Link to unlock, correct-tool mining/drop.
3. World/same-craft/two-craft isolation in both directions with actual frequency/range boundaries.
4. Multiple markers, replacement, actual explosions, final removal/replacement while strong external power remains present.
5. Real handheld/lectern keys/GUI, boarding/departure, rotation/held/release/timeout, logout/rejoin, dimension changes and multiplayer/codec behavior.
6. Actual train-schedule High/Low behavior with public sources; private positives remain invisible.
7. Real craft disassembly/reassembly/split, unload/return and dedicated-server console-save/restart, observing stale power and ACTIVE.

Headless fixtures do not complete these rows. Use the [player guide](player-test-guide.md) to record results.
