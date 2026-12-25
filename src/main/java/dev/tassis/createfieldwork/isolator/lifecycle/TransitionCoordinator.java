package dev.tassis.createfieldwork.isolator.lifecycle;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.isolator.state.IsolationRegistry;
import dev.tassis.createfieldwork.isolator.state.IsolatorBlocks;
import dev.tassis.createfieldwork.isolator.binding.BindingAuthority;
import dev.tassis.createfieldwork.controller.routing.ControllerSources;
import dev.tassis.createfieldwork.wireless.refresh.RefreshScope;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.*;

/** Server-owned affected-only barriers. Failure retains this transaction, not other crafts' commits. */
public final class TransitionCoordinator {
    public record Position(ResourceKey<Level> dimension, BlockPos pos) {
        public Position { pos = pos.immutable(); }
    }

    public record View(long token, Map<CraftKey, Set<BlockPos>> candidates,
                       Map<UUID, BindingAuthority.Grant> grants) {
        public View(long token, Map<CraftKey, Set<BlockPos>> candidates) { this(token, candidates, Map.of()); }
        public View {
            Map<CraftKey, Set<BlockPos>> copy = new HashMap<>();
            candidates.forEach((key, value) -> copy.put(key, Set.copyOf(value)));
            candidates = Map.copyOf(copy);
            grants = Map.copyOf(grants);
        }
    }

    record MarkerMove(Position from, Position to) {}

    private record Frame(String kind, Transaction transaction, boolean root) {}

    static final class Transaction {
        final long id;

        final Set<Position> positions = new HashSet<>();
        final Set<CraftKey> crafts = new HashSet<>();
        final Set<UUID> devices = new HashSet<>();
        final Set<CraftKey> initialized = new HashSet<>();
        final Set<com.simibubi.create.content.redstone.link.IRedstoneLinkable> controllerEndpoints =
            Collections.newSetFromMap(new IdentityHashMap<>());

        final List<MarkerMove> ledger = new ArrayList<>();
        final Set<Position> movedReceivers = new HashSet<>();
        final Map<Position, Boolean> markerIntent = new HashMap<>();
        final Map<CraftKey, Set<BlockPos>> before = new HashMap<>();
        final Set<ResourceKey<Level>> levels = new HashSet<>();

        RefreshScope refreshScope = RefreshScope.none();
        boolean mutated;
        boolean unknownSources;
        boolean failed;
        boolean retryable;
        boolean verified;
        boolean conflict;
        int attempts;

        Transaction(long id) { this.id = id; }

        void absorb(Transaction later) {
            crafts.addAll(later.crafts);
            positions.addAll(later.positions);
            devices.addAll(later.devices);
            controllerEndpoints.addAll(later.controllerEndpoints);
            levels.addAll(later.levels);
            unknownSources |= later.unknownSources;
            movedReceivers.addAll(later.movedReceivers);
            refreshScope = refreshScope.union(later.refreshScope);
            // A verified move can be followed by another move or teardown.
            // Keep any still-unproven ledger; never infer success from a scan.
            if (verified) {
                ledger.clear();
                markerIntent.clear();
            }
            if (!later.verified) {
                ledger.addAll(later.ledger);
                later.markerIntent.forEach(markerIntent::putIfAbsent);
            }
            verified &= later.verified;
        }
    }

    private final FieldworkServerState state;
    private final TransitionCapture capture;
    private final TransitionPostconditions postconditions;
    private final TransitionPublication publication;
    private final Deque<Frame> stack = new ArrayDeque<>();
    private final Map<Position, Set<Long>> positions = new HashMap<>();
    private final Map<CraftKey, Set<Long>> crafts = new HashMap<>();
    private final Map<Long, Transaction> withheld = new LinkedHashMap<>();
    private final Map<Long, Transaction> initializing = new LinkedHashMap<>();
    private final Set<CraftKey> missing = new LinkedHashSet<>();
    private long nextToken;

    public TransitionCoordinator(FieldworkServerState state) {
        this.state = state;
        capture = new TransitionCapture(state, this);
        postconditions = new TransitionPostconditions(state);
        publication = new TransitionPublication(state, capture);
    }
    public boolean active() {
        state.checkThread();
        return !stack.isEmpty();
    }

    public boolean ownsWrite(ServerLevel level, BlockPos pos) {
        state.checkThread();
        if (stack.isEmpty()) return false;
        var tx = stack.peek().transaction;
        return tx.unknownSources || tx.positions.contains(new Position(level.dimension(), pos));
    }

    public Set<Long> failedTokens() {
        state.checkThread();
        return Set.copyOf(withheld.keySet());
    }

    /** A lookup can enqueue a missing live key, never reconstruct it on the radio path. */
    public void missing(CraftKey key) {
        state.checkThread();
        missing.add(key);
    }

    public int pendingCount() {
        state.checkThread();
        return missing.size() + initializing.size() + withheld.size();
    }

    public boolean blocked(ServerLevel level, BlockPos pos, View view) {
        state.checkThread();
        return blocked(positions.get(new Position(level.dimension(), pos)), view);
    }

    public boolean blocked(CraftKey key, View view) {
        state.checkThread();
        return blocked(crafts.get(key), view);
    }

    private boolean blocked(Set<Long> holders, View view) {
        return holders != null && (view == null || holders.size() != 1 || !holders.contains(view.token));
    }

    public void begin(String kind, ServerLevel level, Iterable<BlockPos> input) {
        begin(kind, level, input, null);
    }

    public void beginRemoval(ServerSubLevel craft) {
        var level = craft.getLevel();
        var key = IsolationRuntime.key(craft);
        var markers = state.registry().snapshot(key).positions();
        begin("remove", level, markers, null, key);
        for (var marker : markers) {
            expectMarkerDetached(level, marker);
        }
    }

    public void beginBinding(ServerLevel level, Iterable<BlockPos> input, ControllerSources.BindingChange change) {
        begin("binding", level, input, change);
    }

    public void beginAllocation(ServerLevel level, UUID id) {
        state.checkThread();
        var tx = new Transaction(++nextToken);
        touch(tx, new CraftKey(level.dimension(), id));

        try {
            capture(tx, level, List.of());
            captureControllers(tx);
            tx.refreshScope = tx.refreshScope.union(stageControllers(tx, null));
            state.invalidateVisibility();
            state.refresh().refresh(null, tx.refreshScope);
            beginRegistry(tx);
            stack.push(new Frame("allocate", tx, true));
        } catch (RuntimeException | Error error) {
            fail(tx, error);
            throw error;
        }
    }

    private void begin(String kind, ServerLevel level, Iterable<BlockPos> input, ControllerSources.BindingChange binding) {
        begin(kind, level, input, binding, null);
    }

    private void begin(String kind, ServerLevel level, Iterable<BlockPos> input,
                       ControllerSources.BindingChange binding, CraftKey explicitOwner) {
        state.checkThread();

        var copy = copy(input);
        boolean join = !stack.isEmpty() && (kind.equals("move") || kind.equals("marker")
            || kind.equals("assemble") || explicitOwner != null);
        var tx = join ? stack.peek().transaction : new Transaction(++nextToken);
        tx.unknownSources |= kind.equals("load");

        try {
            if (explicitOwner != null) {
                touch(tx, explicitOwner); // Empty plots have no position from which to infer ownership.
            }
            capture(tx, level, copy);
            for (var pos : copy) {
                position(tx, level, pos);
            }
            if (binding != null) {
                captureBinding(tx, binding);
            }

            captureControllers(tx);
            tx.refreshScope = tx.refreshScope.union(stageControllers(tx, null));

            state.invalidateVisibility();
            // Physical edits need an authorization fence, not a successful
            // receiver callback before the write. Binding changes revoke input.
            if (!join && (binding != null || kind.equals("binding"))) {
                state.refresh().refresh(null, tx.refreshScope);
            }

            beginRegistry(tx);
            stack.push(new Frame(kind, tx, !join));
        } catch (RuntimeException | Error error) {
            // Registry callbacks may throw before a frame exists. Any already
            // installed holder must still have an observable named quarantine.
            fail(tx, error);
            throw error;
        }
    }

    public void expectLoad(ServerLevel level, UUID id) {
        state.checkThread();
        var key = new CraftKey(level.dimension(), id);
        if (SubLevelContainer.getContainer(level).getSubLevel(id) != null) {
            return;
        }
        // Replace a failed, allocation-free load's barrier atomically with this
        // new load attempt. Never release a token holding partial world writes.
        for (var old : List.copyOf(withheld.values())) {
            if (old.unknownSources && old.positions.isEmpty() && old.crafts.equals(Set.of(key))) {
                release(old);
            }
        }
        var tx = stack.peek().transaction;
        touch(tx, key);
        captureControllers(tx);
        tx.refreshScope = tx.refreshScope.union(stageControllers(tx, null));
        state.invalidateVisibility();
        state.refresh().refresh(null, tx.refreshScope);
        beginRegistry(tx);
    }

    public void expectAllocation(ServerLevel level, UUID id) {
        state.checkThread();
        recordAllocation(stack.peek().transaction, new CraftKey(level.dimension(), id));
    }

    public void allocationFailed() {
        state.checkThread();
        stack.peek().transaction.failed = true;
    }

    public void mutating() {
        state.checkThread();
        stack.peek().transaction.mutated = true;
    }
    /** Binding changes can affect remote endpoint networks unrelated to the
     * clicked block/player location. Hold their loaded craft barriers too. */
    public void bindingAffected(ControllerSources.BindingChange change) {
        state.checkThread();
        var tx = stack.peek().transaction;
        captureBinding(tx, change);
        captureControllers(tx);
        tx.refreshScope = tx.refreshScope.union(stageControllers(tx, null));
        state.invalidateVisibility();
        state.refresh().refresh(null, tx.refreshScope);
        beginRegistry(tx);
    }
    /** BindingAuthority reports every delta even while a transition is active. */
    public void bindingDevices(Set<UUID> devices) {
        state.checkThread();
        if (devices.isEmpty()) {
            return;
        }
        if (stack.isEmpty()) {
            state.controllers().changedDevices(devices);
            return;
        }
        var tx = stack.peek().transaction;
        tx.devices.addAll(devices);
        captureControllers(tx);
        tx.refreshScope = tx.refreshScope.union(stageControllers(tx, null));
        state.refresh().refresh(null, tx.refreshScope);
    }
    private void captureBinding(Transaction tx, ControllerSources.BindingChange change) {
        capture.binding(tx, change);
    }
    public void expectMarker(ServerLevel level, BlockPos pos, boolean present) {
        state.checkThread();
        stack.peek().transaction.markerIntent.put(new Position(level.dimension(), pos), present);
    }
    /** A detached craft preserves its blocks in Sable's serialized/holding data;
     * live plot block states are not a stable postcondition after container removal. */
    public void expectMarkerDetached(ServerLevel level, BlockPos pos) {
        state.checkThread();
        stack.peek().transaction.markerIntent.remove(new Position(level.dimension(), pos));
    }
    public boolean unknownPublicationPending() {
        state.checkThread();
        return !stack.isEmpty() || withheld.values().stream().anyMatch(tx -> tx.unknownSources)
            || initializing.values().stream().anyMatch(tx -> tx.unknownSources);
    }

    public void allocated(SubLevel craft) {
        state.checkThread();
        recordAllocation(stack.peek().transaction, IsolationRuntime.key(craft));
    }

    private void recordAllocation(Transaction tx, CraftKey key) {
        touch(tx, key);
        captureControllers(tx);
        tx.refreshScope = tx.refreshScope.union(stageControllers(tx, null));
        state.invalidateVisibility();
        beginRegistry(tx);
    }

    public void destinations(ServerLevel level, Iterable<BlockPos> input) {
        var copy = copy(input);
        var tx = stack.peek().transaction;
        capture(tx, level, copy);
        for (var pos : copy) {
            position(tx, level, pos);
        }
        captureControllers(tx);
        tx.refreshScope = tx.refreshScope.union(stageControllers(tx, null));
        state.invalidateVisibility(); // same-root expansion must invalidate decisive train cache too
        beginRegistry(tx);
    }

    public void markerMove(ServerLevel source, BlockPos from, ServerLevel destination, BlockPos to) {
        var block = source.getBlockState(from);
        if (block.getBlock() instanceof RedstoneLinkBlock && block.getValue(RedstoneLinkBlock.RECEIVER)) {
            stack.peek().transaction.movedReceivers.add(new Position(destination.dimension(), to));
        }
        if (IsolatorBlocks.marker(block)) {
            stack.peek().transaction.ledger.add(new MarkerMove(new Position(source.dimension(), from), new Position(destination.dimension(), to)));
            expectMarker(source, from, false);
            expectMarker(destination, to, true);
        }
    }

    public void end(String kind, boolean success) {
        state.checkThread();

        var frame = stack.pop();
        if (!frame.kind.equals(kind)) {
            throw new IllegalStateException("Unbalanced Fieldwork transaction");
        }

        var tx = frame.transaction;
        tx.failed |= !success;
        if (!frame.root) {
            return;
        }

        if (tx.positions.isEmpty() && tx.crafts.isEmpty()) {
            state.invalidateVisibility();
            return;
        }

        tx.retryable = !tx.failed && !kind.equals("binding");
        // Sable force-loaded plots may deserialize inside ServerLevel's constructor,
        // before MinecraftServer installs that level in its map. Retain all barriers
        // and finish the real load after level registration, never publish empty.
        if (!tx.failed && tx.levels.stream().anyMatch(level -> state.server().getLevel(level) == null)) {
            initializing.put(tx.id, tx);
            return;
        }

        Set<Position> visuals;
        try {
            if (tx.failed || !validLedger(tx)) {
                fail(tx, null);
                return;
            }
            tx.verified = true;
            if (tx.conflict || state.refresh().inProgress()) {
                defer(tx);
                return;
            }
            visuals = publish(tx);
        } catch (RuntimeException | Error error) {
            fail(tx, error);
            throw error;
        }

        if (visuals != null) synchronizeVisuals(visuals);
    }

    public void finishInitialization() {
        state.checkThread();
        for (var tx : List.copyOf(initializing.values())) {
            if (tx.levels.stream().anyMatch(level -> state.server().getLevel(level) == null)) {
                throw new IllegalStateException("Fieldwork load level remains unregistered");
            }
            Set<Position> visuals;
            try {
                if (!validLedger(tx)) {
                    fail(tx, null);
                    initializing.remove(tx.id);
                    continue;
                }
                tx.verified = true;
                visuals = publish(tx);
                initializing.remove(tx.id);
            } catch (RuntimeException | Error error) {
                fail(tx, error);
                initializing.remove(tx.id);
                throw error;
            }
            if (visuals != null) synchronizeVisuals(visuals);
        }
    }

    private void position(Transaction tx, ServerLevel level, BlockPos pos) {
        Position key = new Position(level.dimension(), pos);
        Set<Long> holders = positions.computeIfAbsent(key, ignored -> new HashSet<>());
        if (!holders.isEmpty() && (holders.size() != 1 || !holders.contains(tx.id))) {
            tx.conflict = true;
        }
        holders.add(tx.id);
        tx.positions.add(key);
        var owner = Sable.HELPER.getContaining(level, pos);
        if (owner != null) {
            touch(tx, IsolationRuntime.key(owner));
        }
    }

    private void capture(Transaction tx, ServerLevel level, Collection<BlockPos> input) {
        capture.capture(tx, level, input);
    }

    private void captureControllers(Transaction tx) {
        capture.controllers(tx);
    }

    private RefreshScope stageControllers(Transaction tx, View view) {
        return capture.stageControllers(tx, view);
    }

    void touch(Transaction tx, CraftKey key) {
        tx.levels.add(key.dimension());
        var holders = crafts.computeIfAbsent(key, ignored -> new HashSet<>());
        if (!holders.isEmpty() && (holders.size() != 1 || !holders.contains(tx.id))) {
            tx.conflict = true;
        }
        holders.add(tx.id);
        if (tx.crafts.add(key)) {
            var previous = state.registry().snapshot(key);
            if (previous.status() == IsolationRegistry.Status.READY) {
                tx.before.put(key, previous.positions());
                for (var pos : previous.positions()) {
                    tx.markerIntent.putIfAbsent(new Position(key.dimension(), pos), true);
                }
            }
        }
    }

    /** Registry initialization is an authoritative mutation. It runs only after
     * craft holders are indexed and the selected endpoint footprint is withdrawn. */
    private void beginRegistry(Transaction tx) {
        if (tx.failed) {
            return;
        }
        for (var key : tx.crafts) {
            if (tx.initialized.add(key)) {
                state.registry().begin(key);
            }
        }
    }

    private boolean validLedger(Transaction tx) {
        return postconditions.validLedger(tx);
    }

    /** Named operator repair: verify original intent, save actual blocks, then retry only this token. */
    public boolean repair(long token) {
        state.checkThread();
        var tx = withheld.get(token);
        if (tx == null || active() || !postconditions.repairable(tx)) {
            return false;
        }
        Set<Position> visuals;
        try {
            state.server().saveEverything(true, true, true);
            tx.failed = false;
            visuals = publish(tx);
        } catch (RuntimeException | Error error) {
            fail(tx, error);
            return false;
        }
        if (visuals == null) return false;
        synchronizeVisuals(visuals);
        return true;
    }

    private Set<Position> publish(Transaction tx) {
        var permit = new View(tx.id, Map.of());
        for (var position : tx.positions) {
            if (blocked(positions.get(position), permit)) {
                defer(tx);
                return null;
            }
        }
        for (var key : tx.crafts) {
            if (blocked(key, permit)) {
                defer(tx);
                return null;
            }
        }
        var updates = publication.commit(tx);
        if (updates == null) {
            defer(tx);
            return null;
        }
        release(tx);
        return updates;
    }

    private void synchronizeVisuals(Set<Position> updates) {
        for (var pos : updates) {
            var level = state.server().getLevel(pos.dimension);
            if (level != null) {
                state.visuals().update(level, pos.pos);
            }
        }
    }

    private void defer(Transaction tx) {
        withheld.put(tx.id, tx);
        if (tx.attempts == 0) {
            LogUtils.getLogger().warn("Fieldwork pending {} crafts={} output unconfirmed", tx.id, tx.crafts);
        }
    }

    /** Only completed upstream operations qualify. Recheck the original move evidence
     * before publishing; elapsed time never establishes ownership. */
    public void retryPending() {
        state.checkThread();
        if (active()) return;
        for (var key : Set.copyOf(missing)) {
            var level = state.server().getLevel(key.dimension());
            if (level == null) continue;
            missing.remove(key);
            var craft = SubLevelContainer.getContainer(level).getSubLevel(key.id());
            if (craft == null || craft.isRemoved() || blocked(key, null)
                || state.registry().snapshot(key).status() != IsolationRegistry.Status.INITIALIZING) continue;
            begin("reconstruct", level, List.of(), null, key);
            end("reconstruct", true);
        }
        if (withheld.isEmpty()) return;
        for (var tx : withheld.values().stream().sorted(Comparator.comparingLong(item -> item.id)).toList()) {
            if (!tx.retryable || !withheld.containsKey(tx.id)) continue;
            tx.attempts++;
            Set<Position> visuals;
            try {
                mergePending(tx);
                if (!validLedger(tx)) {
                    if (tx.attempts % 200 == 0) {
                        LogUtils.getLogger().warn("Fieldwork pending {} attempts={} crafts={} unverified moves={}",
                            tx.id, tx.attempts, tx.crafts, tx.ledger);
                    }
                    continue;
                }
                tx.verified = true;
                visuals = publish(tx);
            } catch (RuntimeException error) {
                if (tx.attempts == 1 || tx.attempts % 200 == 0) {
                    LogUtils.getLogger().error("Fieldwork retry {} output unconfirmed", tx.id, error);
                }
                continue;
            }
            if (visuals != null) synchronizeVisuals(visuals);
        }
    }

    private void mergePending(Transaction tx) {
        var related = new TreeSet<Long>();
        var queue = new ArrayDeque<Transaction>();
        queue.add(tx);
        while (!queue.isEmpty()) {
            var current = queue.remove();
            for (var key : current.crafts) collectPending(crafts.get(key), related, queue);
            for (var pos : current.positions) collectPending(positions.get(pos), related, queue);
        }
        for (long id : related) {
            var other = withheld.get(id);
            if (id <= tx.id || other == null || !other.retryable) continue;
            for (var key : other.crafts) crafts.get(key).add(tx.id);
            for (var pos : other.positions) positions.get(pos).add(tx.id);
            tx.absorb(other);
            release(other);
        }
    }

    private void collectPending(Set<Long> holders, Set<Long> related, Deque<Transaction> queue) {
        for (var id : holders) {
            var tx = withheld.get(id);
            if (tx != null && tx.retryable && related.add(id)) queue.add(tx);
        }
    }

    private void fail(Transaction tx, Throwable error) {
        tx.failed = true;
        withheld.put(tx.id, tx);

        for (var key : tx.crafts) {
            try {
                state.registry().fail(key);
            } catch (RuntimeException | Error publication) {
                LogUtils.getLogger().error("Fieldwork failure publication errored for quarantined transaction {} craft {}", tx.id, key, publication);
            }
        }

        try {
            state.invalidateVisibility();
        } catch (RuntimeException | Error publication) {
            LogUtils.getLogger().error("Fieldwork failure classification errored for quarantined transaction {}", tx.id, publication);
        }

        try {
            captureControllers(tx);
            tx.refreshScope = tx.refreshScope.union(stageControllers(tx, null));
            state.refresh().refresh(null, tx.refreshScope);
        } catch (RuntimeException | Error withdrawal) {
            state.controllers().retainRefresh(tx.refreshScope);
            LogUtils.getLogger().error("Fieldwork withdrawal retry failed for quarantined transaction {}", tx.id, withdrawal);
        }

        LogUtils.getLogger().error("Fieldwork withheld transaction {} ({} crafts / {} positions); output withdrawal may be incomplete",
            tx.id, tx.crafts.size(), tx.positions.size(), error);
    }

    private void release(Transaction tx) {
        for (var pos : tx.positions) {
            remove(positions, pos, tx.id);
        }
        for (var key : tx.crafts) {
            remove(crafts, key, tx.id);
        }

        withheld.remove(tx.id);
        initializing.remove(tx.id);
    }

    private static <K> void remove(Map<K, Set<Long>> index, K key, long token) {
        var holders = index.get(key);
        if (holders != null) {
            holders.remove(token);
            if (holders.isEmpty()) {
                index.remove(key);
            }
        }
    }

    public void clear() {
        state.checkThread();
        positions.clear();
        crafts.clear();
        stack.clear();
        withheld.clear();
        initializing.clear();
        missing.clear();
    }

    public static List<BlockPos> copy(Iterable<BlockPos> input) {
        return TransitionCapture.copy(input);
    }
}
