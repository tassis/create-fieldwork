package dev.tassis.createfieldwork.isolator.state;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Verified-membership cache (docs/design/verified-membership.md §§3–6): the
 * production port of the S1 shadow verifier. Query answers are O(1) map reads
 * (N3); verification work happens only on the post-tick loop through bounded
 * queues. R1 gates WORLD on full plot-chunk coverage plus the one-tick
 * materialization guard; R2 publishes PRIVATE from any scan that observed a
 * marker; cadence revalidation re-checks queried WORLD claims at most once per
 * REVALIDATE_INTERVAL ticks. Coverage-unconfirmable scans back off instead of
 * spinning (S1 input (b)); invalidation arrives through real lifecycle events
 * (S1 input (c)): container observers and marker callbacks. Coverage basis is
 * "every bbox chunk position is a loaded holder position" (S1 input (a)); the
 * S1 center-containment gate is dropped. S2-A ran in shadow beside the eager
 * registry; the S2-B flip makes ScopeResolver.craft() read answer() once
 * begun().
 */
public final class VerifiedMembership {
    public enum State { ABSENT, UNVERIFIED, WORLD, PRIVATE }

    static final int REVALIDATE_INTERVAL = 200; // §4 cadence backstop (M)
    static final int GUARD_TICKS = 1;           // §11.2 materialization guard
    static final int SCAN_BUDGET_PER_TICK = 16; // amortized post-tick loop
    /** AC5: slots of the per-tick budget reserved for due revalidations while the scan queue is busy. */
    static final int REVALIDATE_BUDGET_RESERVE = 4;
    static final int ORPHAN_AFTER_TICKS = 2;    // handle gone without observer remove
    static final int RECONCILE_INTERVAL = 6_000;
    static final int RECONCILE_BUDGET_PER_TICK = 16;
    static final int COVERAGE_RETRY_INTERVAL = 200; // S1(b): unconfirmable coverage must not spin
    static final int REFRESH_RETRY_INTERVAL = 10;   // AC2: pacing for a failed drain retry
    static final int REFRESH_RETRY_MAX_INTERVAL = 100; // AC2: retry pacing cap under persistent failure

    private static final class Entry {
        int lastPresenceCheck;

        Entry(int tick) {
            lastPresenceCheck = tick;
        }

        State state = State.UNVERIFIED;
        Set<BlockPos> positions = Set.of();
        int materializedAt = -1;
        int settledAt = -1;
        int lastRevalidated = -1;
        /** AC5: membership tick when this entry's due revalidation was first enqueued; -1 when not queued. */
        int revalidateEnqueuedAt = -1;
        int absentSince = -1;
        String deferredReason = "";
    }

    private final FieldworkServerState state;
    /** AC4: entries are keyed by the full {@link CraftKey} (dimension + UUID), so a same-UUID craft in another dimension can never reuse this entry. */
    private final LinkedHashMap<CraftKey, Entry> entries = new LinkedHashMap<>();
    private final LinkedHashSet<CraftKey> scanQueue = new LinkedHashSet<>();
    private final LinkedHashSet<CraftKey> revalidateQueue = new LinkedHashSet<>();
    private final TreeMap<Integer, LinkedHashSet<CraftKey>> coverageRetries = new TreeMap<>();
    private final LinkedHashSet<CraftKey> refreshQueued = new LinkedHashSet<>();
    /** AC2: a failed drain batch is retained here and retried on a bounded cadence; it is never dropped. */
    private final LinkedHashSet<CraftKey> refreshRetry = new LinkedHashSet<>();
    private int refreshAttempts;
    private int refreshRetryAt = -1;
    /** AC5 diagnostics: revalidations completed and the last enqueue-to-completion latency in ticks. */
    private int revalidationsCompleted;
    private int lastRevalidateLatency = -1;
    private boolean begun;
    private int tick;

    public VerifiedMembership(FieldworkServerState state) {
        this.state = state;
    }

    /** True once {@link #begin(MinecraftServer)} registered observers; the query flip requires this. */
    public boolean begun() {
        return begun;
    }

    /** Registers container observers once per level; called at server start. */
    public void begin(MinecraftServer server) {
        if (begun) return;
        begun = true;
        for (var level : server.getAllLevels()) {
            var container = containerOf(level);
            if (container == null) continue;
            container.addObserver(new SubLevelObserver() {
                @Override public void onSubLevelAdded(SubLevel added) {
                    if (!(added instanceof ServerSubLevel)) return;
                    var key = new CraftKey(added.getLevel().dimension(), added.getUniqueId());
                    var entry = entries.computeIfAbsent(key, id -> new Entry(tick));
                    entry.materializedAt = tick;
                    invalidate(key, entry);
                }
                @Override public void onSubLevelRemoved(SubLevel removed, SubLevelRemovalReason reason) {
                    var key = new CraftKey(removed.getLevel().dimension(), removed.getUniqueId());
                    var dropped = entries.remove(key);
                    if (dropped != null) {
                        scopeChanged(key, dropped.state, State.ABSENT);
                        scanQueue.remove(key);
                        revalidateQueue.remove(key);
                    }
                }
            });
        }
    }

    /** O(1) answer; the first query for an unseen craft materializes a scan (restart recovery). */
    public Scope answer(CraftKey key) {
        // A verified block set alone cannot authorize a failed publication.
        if (refreshRetry.contains(key)) return Scope.PENDING;
        var entry = entries.get(key);
        if (entry == null) {
            entry = materialize(key);
            if (entry == null) return Scope.PENDING;
        }
        return switch (entry.state) {
            case ABSENT -> Scope.PENDING;
            case UNVERIFIED -> Scope.PENDING;
            case WORLD -> {
                if (tick - entry.lastRevalidated >= REVALIDATE_INTERVAL) {
                    if (entry.revalidateEnqueuedAt < 0) entry.revalidateEnqueuedAt = tick;
                    revalidateQueue.add(key);
                }
                yield Scope.WORLD;
            }
            case PRIVATE -> Scope.privateCraft(key);
        };
    }

    private Entry materialize(CraftKey key) {
        var level = state.server().getLevel(key.dimension());
        if (level == null) return null;
        var container = containerOf(level);
        if (container == null || !(container.getSubLevel(key.id()) instanceof ServerSubLevel)) return null;
        var entry = new Entry(tick);
        entry.materializedAt = tick;
        entries.put(key, entry);
        scanQueue.add(key);
        return entry;
    }

    /** Marker seam (S1 input (c): real vanilla callbacks, not the S1 trace mixin). */
    public void markerChanged(ServerLevel level, BlockPos pos, boolean present) {
        if (!begun) return;
        if (IsolatorBlocks.marker(level.getBlockState(pos)) != present) return; // stale event
        var craft = Sable.HELPER.getContaining(level, pos);
        if (craft == null) return; // no membership claim keys on this position
        var key = new CraftKey(craft.getLevel().dimension(), craft.getUniqueId());
        var entry = entries.get(key);
        if (entry == null || entry.state == State.ABSENT) return;
        invalidate(key, entry);
    }

    private void invalidate(CraftKey key, Entry entry) {
        var before = entry.state;
        revalidateQueue.remove(key);
        entry.revalidateEnqueuedAt = -1;
        entry.state = State.UNVERIFIED;
        entry.positions = Set.of();
        entry.settledAt = -1;
        entry.absentSince = -1;
        entry.deferredReason = "";
        scanQueue.add(key);
        scopeChanged(key, before, State.UNVERIFIED);
    }

    public void postTick() {
        if (!begun) return;
        tick++;
        reconcile();
        while (!coverageRetries.isEmpty() && coverageRetries.firstKey() <= tick) {
            for (var key : coverageRetries.pollFirstEntry().getValue()) scanQueue.add(key);
        }
        // AC5: due revalidations keep a reserved slice of the per-tick budget so
        // continuous scan work cannot starve them; the reserve applies only while
        // the revalidate queue is non-empty, and unused scan budget flows to it.
        int reserve = revalidateQueue.isEmpty() ? 0 : Math.min(REVALIDATE_BUDGET_RESERVE, SCAN_BUDGET_PER_TICK);
        int scanBudget = SCAN_BUDGET_PER_TICK - reserve;
        int scansDone = 0;
        for (var key : scanQueue.stream().limit(scanBudget).toList()) {
            scansDone++;
            scanQueue.remove(key);
            var entry = entries.get(key);
            if (entry == null) continue;
            var craft = resolve(key);
            if (craft == null) { if (!orphan(key, entry)) scanQueue.add(key); continue; }
            scan(key, entry, craft);
        }
        int revalidateBudget = reserve + (scanBudget - scansDone);
        for (var key : revalidateQueue.stream().limit(revalidateBudget).toList()) {
            revalidateQueue.remove(key);
            var entry = entries.get(key);
            if (entry == null || entry.state != State.WORLD) continue;
            var craft = resolve(key);
            if (craft == null) { if (!orphan(key, entry)) scanQueue.add(key); continue; }
            scan(key, entry, craft);
            if (entry.revalidateEnqueuedAt >= 0) {
                lastRevalidateLatency = tick - entry.revalidateEnqueuedAt;
                entry.revalidateEnqueuedAt = -1;
                revalidationsCompleted++;
            }
        }
        drainRefresh();
    }

    /**
     * §4: batch the refresh work queued by scope-affecting state changes into one
     * post-tick pass. AC2: a failed batch (index re-derivation, scope capture or the
     * receiver refresh itself, including the 8-pass
     * {@link dev.tassis.createfieldwork.wireless.refresh.WirelessRefresh.Unstable}
     * budget) is retained and retried on a bounded, capped cadence instead of being
     * dropped; receivers keep their last legal output because no zero-output write is
     * ever issued for a failed batch, and persistent failures stay diagnosable in the
     * server log with an attempt count.
     */
    private void drainRefresh() {
        var fresh = Set.copyOf(refreshQueued);
        refreshQueued.clear();
        if (refreshRetryAt >= 0 && tick >= refreshRetryAt && !refreshRetry.isEmpty()) {
            // A failed receiver must not abort unrelated publications due on the same tick.
            var retry = Set.copyOf(refreshRetry);
            refreshRetry.clear();
            refreshRetryAt = -1;
            state.invalidateVisibility();
            publish(retry);
        }
        if (!fresh.isEmpty()) publish(fresh);
    }

    private void publish(Set<CraftKey> crafts) {
        var levels = new HashSet<ResourceKey<Level>>();
        for (var key : crafts) levels.add(key.dimension());
        try {
            // §5 cache re-derivation: a scope change re-indexes the crafts' brass BEs
            // from blocks before the refresh, compacting grants revoked while a craft
            // was unloaded (the block-driven successor of the transaction candidate()).
            state.bindings().reindexCrafts(crafts);
            var scope = state.refresh().affected(levels, crafts, Set.of());
            if (!scope.isEmpty()) state.refresh().refresh(scope);
            // An unrelated publication can succeed while the failed batch is backing off.
            if (refreshRetry.isEmpty()) refreshAttempts = 0;
        } catch (RuntimeException | LinkageError error) {
            refreshRetry.addAll(crafts);
            state.invalidateVisibility();
            refreshAttempts++;
            var delay = Math.min(REFRESH_RETRY_INTERVAL * refreshAttempts, REFRESH_RETRY_MAX_INTERVAL);
            if (refreshRetryAt < 0) refreshRetryAt = tick + delay;
            LogUtils.getLogger().warn("Fieldwork scope refresh failed (attempt {}); {} craft(s) retained for retry in {} ticks",
                refreshAttempts, crafts.size(), refreshRetryAt - tick, error);
        }
    }

    /**
     * §4 refresh seam: a scope-affecting entry state change re-keys the D02
     * visibility epoch and queues one batched WirelessRefresh for the post-tick
     * loop. No-op churn (UNVERIFIED↔UNVERIFIED) keeps the PENDING answer and
     * never queues.
     */
    private void scopeChanged(CraftKey key, State from, State to) {
        if (from == to || key.dimension() == null) return;
        state.invalidateVisibility();
        refreshQueued.add(key);
    }

    /** Re-trigger derived marker visuals after a PRIVATE publication (design §4). */
    private void visuals(CraftKey key, Entry entry) {
        var level = state.server().getLevel(key.dimension());
        if (level == null) return;
        for (var pos : entry.positions) state.visuals().update(level, pos);
    }

    /** Insertion order doubles as the due queue. Reads never reorder or postpone a check. */
    private void reconcile() {
        for (int i = 0; i < RECONCILE_BUDGET_PER_TICK && !entries.isEmpty(); i++) {
            var key = entries.sequencedKeySet().getFirst();
            var entry = entries.get(key);
            if (tick - entry.lastPresenceCheck < RECONCILE_INTERVAL) return;
            entry.lastPresenceCheck = tick;
            entries.putLast(key, entry);
            if (resolve(key) == null && !orphan(key, entry)) scanQueue.add(key);
        }
    }

    /** Container-authoritative handle resolution; O(1) lookup, fail-closed. */
    private ServerSubLevel resolve(CraftKey key) {
        var level = state.server().getLevel(key.dimension());
        if (level == null) return null;
        var container = containerOf(level);
        if (container == null) return null;
        var sub = container.getSubLevel(key.id());
        return sub instanceof ServerSubLevel craft && !craft.isRemoved() ? craft : null;
    }

    private SubLevelContainer containerOf(ServerLevel level) {
        try {
            return SubLevelContainer.getContainer(level);
        } catch (RuntimeException error) {
            return null;
        }
    }

    private boolean orphan(CraftKey key, Entry entry) {
        if (entry.absentSince < 0) {
            entry.absentSince = tick;
            var before = entry.state;
            entry.state = State.ABSENT;
            scopeChanged(key, before, State.ABSENT);
            return false;
        }
        if (tick - entry.absentSince >= ORPHAN_AFTER_TICKS) {
            entries.remove(key);
            return true;
        }
        return false;
    }

    private void scan(CraftKey key, Entry entry, ServerSubLevel craft) {
        var before = entry.state;
        var markers = IsolationRuntime.markers(craft);
        if (!markers.isEmpty()) {
            entry.state = State.PRIVATE;
            entry.positions = Set.copyOf(markers);
            entry.settledAt = tick;
            entry.lastRevalidated = tick;
            entry.deferredReason = "";
            scopeChanged(key, before, State.PRIVATE);
            visuals(key, entry);
            return;
        }
        var coverage = coverage(craft);
        if (entry.state == State.WORLD && coverage != Coverage.FULL) {
            // §4 invalidation: a WORLD claim whose coverage basis is lost fails closed.
            entry.state = State.UNVERIFIED;
            entry.positions = Set.of();
            entry.deferredReason = "";
            scanQueue.add(key);
            scopeChanged(key, State.WORLD, State.UNVERIFIED);
            return;
        }
        boolean guardOk = entry.materializedAt >= 0 && tick - entry.materializedAt >= GUARD_TICKS;
        if (coverage == Coverage.FULL && guardOk) {
            entry.state = State.WORLD;
            entry.positions = Set.of();
            entry.settledAt = tick;
            entry.lastRevalidated = tick;
            entry.deferredReason = "";
            scopeChanged(key, before, State.WORLD);
            return;
        }
        boolean guard = coverage == Coverage.FULL;
        defer(entry, key, guard ? "guard" : "coverage-" + coverage.name().toLowerCase(Locale.ROOT),
            guard ? 1 : COVERAGE_RETRY_INTERVAL);
    }

    /** S1 input (b): guard deferrals retry next tick; unconfirmable coverage backs off to the cadence bound. */
    private void defer(Entry entry, CraftKey key, String reason, int delay) {
        if (!reason.equals(entry.deferredReason)) entry.deferredReason = reason;
        coverageRetries.computeIfAbsent(tick + delay, k -> new LinkedHashSet<>()).add(key);
    }

    private enum Coverage { FULL, PARTIAL, UNDETERMINED }

    /**
     * R1 coverage basis (S1 input (a)): every bounding-box chunk position must
     * be a loaded holder position. Plot bounding boxes are content bounds and
     * may exclude the center anchor by design, so no center gate is applied.
     * A missing box still fails closed to UNDETERMINED.
     */
    private Coverage coverage(ServerSubLevel craft) {
        var box = craft.getPlot().getBoundingBox();
        if (box == null) return Coverage.UNDETERMINED;
        // An interrupted allocation can expose EMPTY before any holder exists.
        // Require evidence of a loaded plot, without requiring a center chunk.
        if (box.minX() > box.maxX() || box.minY() > box.maxY() || box.minZ() > box.maxZ()) {
            return craft.getPlot().getLoadedChunks().iterator().hasNext() ? Coverage.FULL : Coverage.UNDETERMINED;
        }
        var loaded = new HashSet<ChunkPos>();
        for (var holder : craft.getPlot().getLoadedChunks()) loaded.add(holder.getPos());
        int x0 = Math.floorDiv(box.minX(), 16), x1 = Math.floorDiv(box.maxX(), 16);
        int z0 = Math.floorDiv(box.minZ(), 16), z1 = Math.floorDiv(box.maxZ(), 16);
        long span = (long) (x1 - x0 + 1) * (z1 - z0 + 1);
        if (span > 65536) return Coverage.PARTIAL;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++)
            if (!loaded.contains(new ChunkPos(x, z))) return Coverage.PARTIAL;
        return Coverage.FULL;
    }

    public State stateOf(CraftKey key) {
        var entry = entries.get(key);
        return entry == null ? State.ABSENT : entry.state;
    }

    /** True when pos is a marker currently indexed by a PRIVATE craft (visual authority). */
    public boolean indexed(CraftKey key, BlockPos pos) {
        var entry = entries.get(key);
        return entry != null && entry.state == State.PRIVATE && entry.positions.contains(pos);
    }

    /** Read-only marker-index snapshot; constant-time, never scans blocks. */
    public Set<BlockPos> positions(CraftKey key) {
        var entry = entries.get(key);
        return entry == null ? Set.of() : Set.copyOf(entry.positions);
    }

    public int entryCount() {
        return entries.size();
    }

    /** AC2 diagnostics: crafts retained in the failed-refresh retry batch (read-only). */
    public int refreshRetriedCrafts() {
        return refreshRetry.size();
    }

    /** AC2 diagnostics: consecutive failed drain attempts since the last success (read-only). */
    public int refreshAttempts() {
        return refreshAttempts;
    }

    /** AC5 diagnostics: revalidations completed since the last clear (read-only). */
    public int revalidationsCompleted() {
        return revalidationsCompleted;
    }

    /** AC5 diagnostics: last enqueue-to-completion revalidation latency in ticks; -1 when never measured (read-only). */
    public int lastRevalidateLatency() {
        return lastRevalidateLatency;
    }

    public Map<String, Object> stateDump() {
        var out = new LinkedHashMap<String, Object>();
        for (var e : entries.entrySet()) {
            out.put(e.getKey().toString(), Map.of("state", e.getValue().state.name(),
                "dimension", e.getKey().dimension().location().toString(),
                "positions", e.getValue().positions.size(), "settledAt", e.getValue().settledAt));
        }
        return out;
    }

    public void clear() {
        entries.clear();
        scanQueue.clear();
        revalidateQueue.clear();
        coverageRetries.clear();
        refreshQueued.clear();
        refreshRetry.clear();
        refreshAttempts = 0;
        refreshRetryAt = -1;
        revalidationsCompleted = 0;
        lastRevalidateLatency = -1;
        begun = false;
    }

}
