# Production V1 Mixin Audit

Pinned artifacts/hashes: [`smoke/artifacts.lock`](../../smoke/artifacts.lock).
Configurations: `src/main/resources/create_fieldwork.base.mixins.json` and
`create_fieldwork.integration.mixins.json`, both
`required=true/defaultRequire=1`. The integration config is metadata-gated by
Sable, Aeronautics and Simulated. This audit was recorded against `0.1.0-dev`
candidates on the pinned stack; it is not a cross-version compatibility claim.

The 2026-11-07 scoped revision added no main injection points. Update entry now receives actual ServerLevel to record reentrant scope; controller/mutation internals use selection and PRIVATE non-boundary fast paths. Inspection found two Sable bridges/main wrappers, one Operation each, with aggregate slot4 retained. The durable findings are recorded here; local `.audit/` bytecode dumps are optional raw evidence. See [scoped regression/counters](scoped-refresh.md).

## Targets and evidence

Method signatures below use short class names; source contains actual descriptors/targets and strict counts. WrapMethod targets unique methods or full descriptors; each Inject/WrapOperation uses explicit require/allow.

| Feature-qualified mixin | Target/match | Purpose/evidence |
|---|---|---|
| `platform.MinecraftServerMixin` | `MinecraftServer.stopServer()V` RETURN1; instance accessor | Phase close; no process-global server map |
| `wireless.RedstoneLinkNetworkMixin` | `updateNetworkOf(LevelAccessor,IRedstoneLinkable)V` WrapMethod; `withinRange(IRedstoneLinkable,IRedstoneLinkable)Z` ordinal0/1, each1 | Reject missing server positions before projection; original operation once for located pairs then scope; targeted cold refresh prevents aggregate leakage; range7/15 and rotation |
| Same | update RETURN1, `@Local(ordinal=0) int power` | Custom non-LinkBehaviour target callback; installed aggregate slot4; callback/fault cases |
| `wireless.SimulatedReceiverMixin` | `AbstractLinkedReceiverBlockEntity.updateSignal()V` WrapMethod; first `getTransmittedStrength()I`, ordinal0, require1/allow1 | Deny before loop's second read; retain direction/raw/power; 7/15 and synchronous withdrawal |
| `wireless.TrainConditionMixin` | `tickCompletion(Level,Train,CompoundTag)Z` WrapMethod; its `hasAnyLoadedPower(Couple)Z` INVOKE require1/allow1 | WORLD visibility/cache/PENDING; invalidate the check on missing or mismatched context, including LOW |
| `wireless.NetworkRegistrationMixin` | `addToNetwork`, `removeFromNetwork` and `onUnloadWorld(LevelAccessor)` WrapMethod, one exact method each | Visibility and publication tracking; only manual controller entries participate in ownership snapshots and failed-add cleanup |
| `wireless.LinkPublicationMixin` | `RedstoneLinkBlockEntity.read(CompoundTag,HolderLookup.Provider,boolean)V` TAIL require1/allow1 | Record a pending transmitter read into an attached server block entity before registration |
| `controller.routing.ManualControllerEntryMixin` | `LinkedControllerServerHandler$ManualFrequencyEntry` interface/unique fields; no replacement | Provenance/session/published-scope metadata |
| `controller.routing.ControllerPacketMixin` | `handleItem`'s `receivePressed(...)V` INVOKE require1/allow1 | Validated server packet context for handheld/lectern input |
| `controller.routing.ControllerHandlerMixin` | `receivePressed`'s `Collection.add(Object)Z` and `ManualFrequencyEntry.updatePosition(BlockPos)V`, each INVOKE require1/allow1 | Managed native-add recovery and accepted position/source reconciliation; no tick injection |
| `controller.session.PlayerInventoryMixin` | `setItem` WrapMethod once; eight RETURN targets including `pickSlot`, each require1/allow1 except `removeItemNoUpdate` require2/allow2 | Keep absolute slot indices, skip unrelated writes and empty indexed removals, observe pick after native selection and swap |
| `controller.session.PlayerHandMixin` | `Player.setItemSlot` RETURN require1/allow1 | Reconcile committed main/offhand writes only, including direct equip and hand swap |
| `controller.session.PlayerGameModeMixin` | `ServerPlayerGameMode.changeGameModeForPlayer`, immediately after the `setGameModeForPlayer` INVOKE require1/allow1 | Observe committed changes from player and direct calls before outbound updates |
| `controller.session.PlayerActionMixin` | `handleSetCarriedItem` RETURN require1/allow1 | Direct selected-slot write; both drop packets already reach `Inventory.removeItem(II)` |
| `controller.session.PlayerDimensionMixin` | `ServerPlayer.changeDimension`, one WrapMethod | Withdraw/reconcile across dimension changes |
| `controller.lectern.LecternControllerIdentityMixin` | `setController` WrapMethod; `startUsing`, `stopUsing`, `createLinkedController`, `dropController`, `write`, `writeSafe`, `read`, each require1/allow1 | Device/reset identity persistence and lectern endpoint reconciliation |
| `controller.lectern.ControllerInteractionMixin` | `LinkedControllerItem.onItemUseFirst` and `use`, HEAD cancellable require1/allow1 | Server-authorized reset/binding interaction priority |
| `schematic.StructureTemplateAccessor` | `StructureTemplate.palettes` accessor | Exact template palette access; no injection replacement |
| `schematic.client.SchematicTransformationAccessor` | Accessors for rotation, current/previous position and target | Narrow transformation state access |
| `schematic.client.SchematicHandlerMixin` | `findBlueprintInHand(Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/item/ItemStack;` WrapMethod once, four hooks require1/allow1 plus renderer INVOKE require3/allow3 | Call upstream first, exclude incomplete schematics, allow offhand fallback; sync/capture/input, local Position acknowledgement and three mirrored ghost passes |
| `schematic.client.SchematicRendererMixin` | `drawLayer` block-state INVOKE and `render` BE-helper INVOKE, each require1/allow1 | Hidden-ghost model and block-entity submission masks |
| `schematic.client.SchematicOffhandOverlayMixin` | `SchematicHotbarSlotOverlay.renderOn` HEAD cancellable require1/allow1 | Suppress native selected-slot overlay for offhand assistance |
| `schematic.client.ClientBlockChangesMixin` | `LevelChunk.setBlockState` RETURN require1 | Coalesce native schematic cache rebuild after client block changes |

These 17 common and five client entries match the 22 classes listed across the two
strict production configs. No `Level#getSignal` interception, player-move
authority hook or replacement of the full network handler is used.

### Controller mutation and removal checks (2026-12-27)

The `pickSlot` return covers the survival pick packet's direct list writes.
`replaceWith` writes all 41 slots through `setItem`, then assigns `selected`.
The wrapper calls vanilla `setItem` once with the original arguments and
checks the absolute slot after completion. The game-mode injection follows
the sole committed write, after cancellation and unchanged-mode exits.

The former `SmartBlockEntity.setRemoved` injection is gone. Create 6.0.10
marks the instance removed through its superclass, skips `remove()` for
chunk unload, then calls `invalidate()` on both paths. Its behaviour consumer
invokes `BlockEntityBehaviour.unload()V`. `LecternRemovalBehaviour` uses
`attachBehaviourLate` during server input capture, including before the first
lectern tick. It adds no per-tick controller checks or persistent data.
Withdrawal still follows superclass capability notifications and now runs
inside Create's behaviour iteration. Relative order with other behaviours
is unspecified. Recheck the two removal paths on Create upgrades.
See the [comparison and regression results](redstone-link-isolator-acceptance.md#controller-mutations-and-lectern-removal--2026-12-27).

### External input checks (2026-12-27)

The pinned Sable redirect projects two distinct endpoints with
`JOMLConversion.atCenterOf` before the scope check. Both existing range
wrappers check for missing server positions first. This adds location reads
to the pair path and assumes getters are stable for the operation. Valid
pairs still use the original projection, frequency and distance rules.
The controller position snapshot also tolerates a missing previous position
so a valid packet can restore the entry.

Create's `findBlueprintInHand` tests file presence. `loadSettings` can
return before setting bounds, but `DeployTool.updateSelection` reads
`getBounds().getCenter()` on an active handler. The selection wrapper
discards an incomplete result only when it is the handler's active stack.
Both hands require bounds for Fieldwork selection. See the
[fault and recovery checks](redstone-link-isolator-acceptance.md#external-input-checks--2026-12-27).

### Removal tests and replacements (2026-12-27)

Disabling each of the previous 25 entries individually exposed a failing
probe for each. Missing interfaces and accessor class-loading failures show
where callers depend on a transformation. They do not prove a separate
Mixin is required. Two substitutions passed independent probes:

- The optional integration registers `ControllerReset.onCrafted` for
  `PlayerEvent.ItemCraftedEvent`. On the pinned stack the event occurs
  after `onCraftedBy` for a positive removal count, before ingredient
  consumption. This removes the injection into vanilla `ResultSlot`.
- `SchematicHandlerMixin` implements the ordinary `SchematicHandlerAccess`
  interface using its existing `activeHotbarSlot:I` and `syncCooldown:I`
  shadows. Client code can read the slot and clear the cooldown. There is
  no second accessor transformation or new injection point. Both private
  field names still need verification on Create upgrades.

`ManualControllerEntryMixin` retains source and publication metadata. Its
former `restricted` flag only traveled through snapshot and restore paths.
Authorization uses the current source and published scope.

Two omissions needed more targeted checks. Chunk indexing covered the
original packed-load test without `LinkPublicationMixin`, but a newly
attached transmitter read then let a LOW condition complete early.
Without `ClientBlockChangesMixin` a matching ghost stayed hidden on the
next comparison tick after the block changed. See the
[combined verification](redstone-link-isolator-acceptance.md#mixin-reduction--2026-12-27).

### Compatibility review (2026-12-27)

`ServerGamePacketListenerImpl.handlePlayerAction` no longer needs a match on
all six returns. The pinned swap and drop paths reach the hand and inventory
methods below. `handleSetCarriedItem` writes the selected index directly, so
the packet hook remains. The game-mode callback can be cancelled before the
write. Dimension travel needs withdrawal before the call and restoration if
the transfer does not complete. See the [controller constraints](../design/controller-binding-v02.md).

The train adapter wraps
`tickCompletion(Lnet/minecraft/world/level/Level;Lcom/simibubi/create/content/trains/entity/Train;Lnet/minecraft/nbt/CompoundTag;)Z`
and its single `hasAnyLoadedPower(Lnet/createmod/catnip/data/Couple;)Z` call.
Create writes `LastChecked` before reading power and inverts the result for
LOW. The outer wrapper therefore rejects the entire check and removes the
stamp if the prepared answer was lost or the frequency changed.

`RedstoneLinkNetworkHandler.addToNetwork` and `removeFromNetwork` each use
`(Lnet/minecraft/world/level/LevelAccessor;Lcom/simibubi/create/content/redstone/link/IRedstoneLinkable;)V`.
For ordinary server endpoints Fieldwork invalidates visibility and records
successful LinkBehaviour publication. Only manual entries need provenance
capture before Create calls receivers and rollback if insertion fails.
See [regression evidence](redstone-link-isolator-acceptance.md#mixin-compatibility-and-controller-retries--2026-12-27).

The lectern guard uses the original weak reference and the loaded chunk's existing entry.
An immediate level lookup can create a replacement during the removal loop.
For `setController`, failed native assignments retain Create's own program
write unless the old or incoming controller carries a Fieldwork device or
pending reset. Those two fields must stay paired with the program.
See the [removal and assignment checks](redstone-link-isolator-acceptance.md#lectern-removal-and-assignment--2026-12-27).

The remaining compatibility risks depend on the installed transformations:

- The two Create range calls, local aggregate and first Simulated strength
  read are sensitive to changes in loop order and local variables. Keep the
  strict matches and recheck the transformed methods on upgrades.
- Controller packet capture, manual entry metadata and the handler's two
  operations preserve provenance across insertion and heartbeat. Create adds
  the radio before its collection entry; removing recovery for a rejected
  collection insert would leave a transmitter without its player entry.
- `Inventory` writes and controller interactions protect immediate withdrawal
  and pending-reset denial. The crafting event covers actual extraction.
- Client chunk invalidation still observes `LevelChunk.setBlockState` returns.
  The handler rejects other worlds and positions outside the current comparison.
  The renderer depends on Create's block and block-entity submission calls.
  Keep external renderer and shader combinations in player acceptance.

## Lifecycle ordering follow-up (2026-11-22)

An audit after the direct-Sable-allocation fix found no mixin that assumes an
outer transaction barrier; since R1 there is no transaction layer at all, and
lectern reconciliation during a craft transition simply resolves the affected
endpoints as `PENDING` from the verified-membership cache.
`ServerPlayer#setGameMode` remains a server-authority mutation: its
reconciliation reaches the common owner-thread check and intentionally fails fast
rather than silently accepting an off-thread game-mode write.

The audit did find one adjacent event-ordering defect outside the mixin list.
`FieldworkChunkEvents` queued off-thread load/unload intent, while a newer
server-thread event could execute immediately. Per-server, per-dimension and
per-chunk generations now allow only the latest callback to mutate publication,
Simulated-receiver and smart-binding indexes; server close invalidates queued
generations. Three JUnit checks cover stale-event rejection, key independence and
close invalidation. The ordinary lifecycle and binding server phases remain
regression evidence, not a claim that the pinned runtime naturally reproduced an
off-thread chunk callback race.

### Controller target descriptors

The pinned Create6.0.10 and Minecraft1.21.1 controller/session seams use these
exact JVM descriptors. Cardinalities remain those in the table above.

| Owner | Method descriptor |
|---|---|
| `LinkedControllerInputPacket` | `handleItem(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/ItemStack;)V` |
| `LinkedControllerServerHandler` | `receivePressed(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Ljava/util/UUID;Ljava/util/List;Z)V` |
| `Collection` invocation in `receivePressed` | `add(Ljava/lang/Object;)Z` |
| `ManualFrequencyEntry` invocation in `receivePressed` | `updatePosition(Lnet/minecraft/core/BlockPos;)V` |
| `Inventory` | `setItem(ILnet/minecraft/world/item/ItemStack;)V`; `pickSlot(I)V`; `removeItem(II)Lnet/minecraft/world/item/ItemStack;`; `removeItem(Lnet/minecraft/world/item/ItemStack;)V`; `removeItemNoUpdate(I)Lnet/minecraft/world/item/ItemStack;`; `dropAll()V`; `clearContent()V`; `replaceWith(Lnet/minecraft/world/entity/player/Inventory;)V`; `setChanged()V` |
| `Player` | `setItemSlot(Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/item/ItemStack;)V` |
| `ServerPlayer` | `changeDimension(Lnet/minecraft/world/level/portal/DimensionTransition;)Lnet/minecraft/world/entity/Entity;` |
| `ServerPlayerGameMode` | `changeGameModeForPlayer(Lnet/minecraft/world/level/GameType;)Z`; after `setGameModeForPlayer(Lnet/minecraft/world/level/GameType;Lnet/minecraft/world/level/GameType;)V` |
| `ServerGamePacketListenerImpl` | `handleSetCarriedItem(Lnet/minecraft/network/protocol/game/ServerboundSetCarriedItemPacket;)V` |
| `LecternControllerBlockEntity` | `setController(Lnet/minecraft/world/item/ItemStack;)V`; `startUsing(Lnet/minecraft/world/entity/player/Player;)V`; `stopUsing(Lnet/minecraft/world/entity/player/Player;)V`; `createLinkedController()Lnet/minecraft/world/item/ItemStack;`; `dropController(Lnet/minecraft/world/level/block/state/BlockState;)V`; `write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V`; `writeSafe(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V`; `read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V` |
| `LinkedControllerItem` | `onItemUseFirst(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;`; `use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;` |

The packet wrapper invokes the exact `receivePressed` descriptor above. The
handler wrappers invoke the exact `Collection.add` and `ManualFrequencyEntry`
descriptors above. Any descriptor or call-count change in the pinned artifacts is
a stop-and-reaudit condition.

## Client-only opacity follow-up (2026-11-08)

`schematic.client.SchematicHandlerMixin` wraps exactly the three
`SchematicRenderer.render(PoseStack,SuperRenderTypeBuffer)V` calls in the world
`SchematicHandler.render(PoseStack,SuperRenderTypeBuffer,Vec3)V` overload
(`require=3`, `allow=3`). These are normal and both mirrored ghost branches.
The active handler slot must be40 and the currently selected actual stack must
still be that handler's offhand stack. Otherwise the original buffer is passed.
The adapter remaps chunk layers to native translucent and multiplies emitted
vertex alpha; custom BE render types remain native. No full renderer replacement,
cached-mesh mutation or global shader-color state is introduced.

The exact pinned Create class resource is checked by ASM in JUnit without client
loading; new build/JUnit98 plus main schematic329 passed. This is descriptor/
call-site and vertex-data evidence, **not client transformation or visual alpha
acceptance**. See [current opacity boundary/player checks](schematic-client-v02.md#current-follow-up-iris-and-hiding-completed-ghosts-2026-11-08).

## Native Position acknowledgement (2026-11-13)

`schematic.client.SchematicHandlerMixin` additionally wraps the unique
`ISchematicTool.handleRightClick()Z` interface invocation in
`SchematicHandler.onMouseInput(IZ)Z`, with `require=1/allow=1`. The original call
runs exactly once and retains its return value; the earlier controller-priority
HEAD hook and native eligibility checks remain before that invocation.

Only a successful `DeployTool` action can advance Fieldwork's prior selection
snapshot. Common policy requires the same world/player/slot/ItemStack and prior
snapshot identity, an accepted pre-action stack, and no changes other than native
deployed/anchor writes. The item must agree with the native handler's deployed
state and transformation's raw `target` through the existing accessor. This is
intentionally not `getAnchor()`: pinned `DeployTool` stores the same target in the
item and passes it to `startAt`/`moveTo`, while anchor conversion is separate.
No coordinate offset, transform reset, replacement renderer or new sync packet is
introduced. Both hand-selection paths retain native tool math.

ASM tests read the pinned Create classes without loading the client and check the
unique invocation, deployed/anchor component writes before start/move/dirty/deploy,
and raw target storage. Common native ItemStack acceptance checks the guard and
rejection policy; it does not invoke the client wrapper, test its tool/success
branches at runtime or prove that client mixin transformation applied. Actual
Position and Iris acceptance remains in the [client record](schematic-client-v02.md).

## Offhand contact-depth follow-up (2026-11-13)

No injection point, descriptor or cardinality changes. The same three scoped
normal/mirror ghost wrappers use the existing offhand selection gate. Only
`OffhandProjectionBuffer`'s chunk-layer destination changes, to the stable
`OffhandProjectionRenderType.TYPE` singleton; non-chunk types and mainhand remain
native. The custom type preserves native entity-translucent state/format/sorting/
outline and changes only layering to VIEW_OFFSET_Z_LAYERING. Native LEQUAL depth
test and color/depth writes remain enabled; vertices and deployment coordinates
are not changed.

Pinned `DefaultSuperRenderTypeBuffer` forwards early/default/late acquisition to
their distinct `BufferSource`s and `draw(type)` passes the same type into all three
`endBatch(type)` calls. Both old entity-translucent and new custom types are absent
from its fixed-buffer list, so switching types can also cause implicit draws.
The native RenderType setup/draw/clear lifecycle scopes the model-view bias to the
actual batch, not the wrapper's vertex-submission interval. No eager per-renderer
flush or persistent GL toggle is introduced.

Five new ASM checks inspect pinned class resources and the candidate without
client/GL initialization: native/custom state equivalence except layering,
depth/output defaults, view-layer push/scale/apply and pop/apply, stable remap key/
non-chunk passthrough, and exact phase/argument forwarding plus setup/draw/clear
ordering. These establish source/bytecode structure, not GPU state or Iris visual
correctness. See [candidate evidence and player checks](schematic-client-v02.md#contact-face-flicker-report--2026-11-13).

## Installed transformation

The real installer export of `RedstoneLinkNetworkHandler.class` was inspected with
Docker Java21 `javap -p -c`. The durable summary is:

- Lines200–242 retain Sable `projectComparisons` and both logicalPose projections.
- Lines323–414 contain main source/receiver wrappers with one `Operation.call` each.
- Lines523–578 bridges still invoke Sable's redirect.
- Original loops enter main ordinal0/1 wrappers at lines638/712.
- RETURN lines719–727 pass original aggregate slot4 to customReceiver handling.

Line numbers identify that export only. Bytecode proves composition; dynamic main-only assertions establish scope/range/callback/lifecycle effects.

## Split and ownership revision

No production injection targets the heatmap. `assembleBlocks(ServerLevel,BlockPos,Iterable,BoundingBox3ic):ServerSubLevel`
is the child boundary, including an air-only request. No full-parent non-air
intersection determines participation. `moveBlocks(ServerLevel,AssemblyTransform,Iterable):void`
also covers independent transfers. In the audited transformed method on both
stacks, `beforeMove` (380) precedes save (407), destination write (529),
restore (569), `afterMove` (604), neighbor notification (763) and source
clearing (892). Per-block callbacks cannot prove batch completion, and a
destination can skip placement callbacks. Keep the before/after footprint
and validate marker transfer independently of normal return.

Container addition precedes content restoration; removal notification precedes
UUID deletion. Fieldwork uses the container observer for both events and leaves
allocation cleanup to Sable. Empty bounds without holders stay PENDING. Disassembly needs
the returning WORLD footprint. Native registration handles normal endpoints; a
restored Create receiver may still be absent from its bucket. Use its destination
BE at the existing targeted `updateNetworkOf` seam. No extra receiver, vanilla
signal or physics hook.

## Driver isolation

The `src/tools/acceptance/` tool has network-lifecycle, dimension-travel,
lectern-assignment, marker-write, scribing-print, binding
ledger/grant/refresh and visual faults plus refresh, simulated and
controller-work counters. Driver-only flags never supply authorization or scope
answers or ship. Fault injections supply no-op/throw/nested inputs; counters
observe work without changing behavior. Fault mixins hook surviving decision
points (the bounded refresh drain, `reconcileOne`, the binding ledger/grant
paths, `IsolationRuntime.visual`), not removed transaction machinery. The S0
trace mixins are phase-gated on `fieldwork.acceptance.phase=s0`.

Historical `testmod` runs without main. Use `verifyFieldworkAcceptance`, not prototype passes, for production evidence.

## Later client visibility and mode scope

The later `SchematicRendererMixin` adds strict1/1 hooks for the virtual
`SchematicLevel.getBlockState` call in `drawLayer` and native entity-helper call in
`render`. Confirmed source-coordinate mask entries skip model/BE submissions;
native entity ordinals/error bits and both mirror offsets are retained. Native
cache rebuilds are bounded/coalesced; mask coordinate and volume guards have
unit/native checks. The owner reported Iris/ghost candidate f0f3a49 OK.

The subsequent offhand-only assistance clarification gates comparison work,
template capture, extra HUD, controller-priority dispatch and early inventory-sync
flush with the active offhand selection. Main-hand render receives native buffer/
empty mask. Hooks remain installed for hand-selection/sync support; this is not
a zero-interception claim. That dated integrated recheck passed build/JUnit103,
schematic329 and native controller/lectern passthrough policy checks; see its scope
section in the client record for the corresponding artifact and pending mode check.
