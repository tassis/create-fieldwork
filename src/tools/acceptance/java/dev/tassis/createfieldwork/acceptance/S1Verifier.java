package dev.tassis.createfieldwork.acceptance;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.tassis.createfieldwork.isolator.lifecycle.IsolationRuntime;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.isolator.state.IsolatorBlocks;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * S1 shadow lazy verified-membership cache (docs/design/verified-membership.md
 * §§3–6). Tooling-only: never writes production state; its answers are diffed
 * against the eager registry by the driver, never fed back into behavior.
 * Query path is O(1) (N3): scans happen only on the post-tick loop through
 * bounded queues. R1 gates WORLD on full plot coverage plus the one-tick
 * materialization guard; R2 publishes PRIVATE from any scan that observed a
 * marker; cadence revalidation re-checks queried WORLD claims at most once per
 * M ticks. The runtime coordinate space of the plot bounding box is not pinned
 * by S0, so the first scan of each craft logs the pairing of bounding box,
 * center chunk and loaded-chunk positions and fail-closes coverage when the
 * spaces do not agree.
 */
public final class S1Verifier {
    public enum State { ABSENT, UNVERIFIED, WORLD, PRIVATE }

    static final int REVALIDATE_INTERVAL = 200; // §4 cadence backstop (M)
    static final int GUARD_TICKS = 1;           // §11.2 materialization guard
    static final int SCAN_BUDGET_PER_TICK = 16; // amortized post-tick loop
    static final int ORPHAN_AFTER_TICKS = 2;    // uuid gone from container without observer remove
    static final int RECONCILE_INTERVAL = 100;  // backstop sweep for silent ghost entries

    private static S1Verifier active;

    private static final class Entry {
        State state = State.UNVERIFIED;
        Set<BlockPos> positions = Set.of();
        int materializedAt = -1;
        int settledAt = -1;
        int lastRevalidated = -1;
        int absentSince = -1;
        String deferredReason = "";
        boolean spaceLogged;
    }

    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private final LinkedHashSet<UUID> scanQueue = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> revalidateQueue = new LinkedHashSet<>();
    private ServerLevel level;
    private SubLevelContainer container;
    private int tick;
    private boolean registered;

    /** Marker-seam hook from the phase-gated trace mixin; no-op outside S1. */
    public static void markerCallback(Level level, BlockPos pos) {
        if (active == null || !(level instanceof ServerLevel server)) return;
        boolean present = IsolatorBlocks.marker(level.getBlockState(pos));
        var craft = Sable.HELPER.getContaining(server, pos);
        S1Facts.event("marker.callback", "pos", pos.toString(), "present", present,
            "craft", craft == null ? "-" : shortId(craft.getUniqueId()));
        if (craft == null) return;
        var entry = active.entries.get(craft.getUniqueId());
        if (entry == null || entry.state == State.ABSENT) return;
        var before = entry.state;
        entry.state = State.UNVERIFIED;
        entry.positions = Set.of();
        entry.deferredReason = "";
        active.scanQueue.add(craft.getUniqueId());
        S1Facts.count("marker.invalidate");
        S1Facts.event("marker.invalidate", "craft", shortId(craft.getUniqueId()),
            "pos", pos.toString(), "present", present, "from", before.name());
    }

    void begin(ServerLevel level, int startTick) {
        this.level = level;
        this.tick = startTick;
        this.container = SubLevelContainer.getContainer(level);
        this.registered = true;
        active = this;
        container.addObserver(new SubLevelObserver() {
            @Override public void onSubLevelAdded(SubLevel added) {
                var entry = entries.computeIfAbsent(added.getUniqueId(), id -> new Entry());
                entry.state = State.UNVERIFIED;
                entry.positions = Set.of();
                entry.materializedAt = tick;
                entry.settledAt = -1;
                entry.absentSince = -1;
                entry.deferredReason = "";
                scanQueue.add(added.getUniqueId());
                S1Facts.event("observer.added", "craft", shortId(added.getUniqueId()), "tick", tick);
            }
            @Override public void onSubLevelRemoved(SubLevel removed, SubLevelRemovalReason reason) {
                entries.remove(removed.getUniqueId());
                scanQueue.remove(removed.getUniqueId());
                revalidateQueue.remove(removed.getUniqueId());
                S1Facts.event("observer.removed", "craft", shortId(removed.getUniqueId()),
                    "reason", String.valueOf(reason), "tick", tick);
            }
        });
    }

    /** O(1) shadow answer; WORLD queries append a rate-limited revalidation. */
    Scope answer(CraftKey key) {
        var entry = entries.get(key.id());
        if (entry == null) { S1Facts.count("answer.absent"); return Scope.PENDING; }
        return switch (entry.state) {
            case ABSENT -> { S1Facts.count("answer.absent"); yield Scope.PENDING; }
            case UNVERIFIED -> {
                S1Facts.count("answer.unverified");
                scanQueue.add(key.id());
                yield Scope.PENDING;
            }
            case WORLD -> {
                S1Facts.count("answer.world");
                if (tick - entry.lastRevalidated >= REVALIDATE_INTERVAL && revalidateQueue.add(key.id())) {
                    S1Facts.count("revalidate.enqueued");
                    S1Facts.event("revalidate.enqueued", "craft", shortId(key.id()), "tick", tick,
                        "sinceRevalidated", tick - entry.lastRevalidated);
                }
                yield Scope.WORLD;
            }
            case PRIVATE -> { S1Facts.count("answer.private"); yield Scope.privateCraft(key); }
        };
    }

    State stateOf(CraftKey key) {
        var entry = entries.get(key.id());
        return entry == null ? State.ABSENT : entry.state;
    }

    void postTick(int currentTick) {
        if (!registered) return;
        tick = currentTick;
        if (currentTick > 0 && currentTick % RECONCILE_INTERVAL == 0) reconcile(currentTick);
        int budget = SCAN_BUDGET_PER_TICK;
        for (var uuid : List.copyOf(scanQueue)) {
            if (budget-- <= 0) break;
            scanQueue.remove(uuid);
            var entry = entries.get(uuid);
            if (entry == null) continue;
            var craft = containerCraft(uuid);
            if (craft == null) { if (!orphan(uuid, entry)) scanQueue.add(uuid); continue; }
            scan(craft, IsolationRuntime.key(craft), "scheduled");
        }
        for (var uuid : List.copyOf(revalidateQueue)) {
            if (budget-- <= 0) break;
            revalidateQueue.remove(uuid);
            var entry = entries.get(uuid);
            if (entry == null || entry.state != State.WORLD) continue;
            var craft = containerCraft(uuid);
            if (craft == null) { if (!orphan(uuid, entry)) scanQueue.add(uuid); continue; }
            scan(craft, IsolationRuntime.key(craft), "revalidate");
            S1Facts.count("revalidate.run");
        }
    }

    /**
     * Backstop sweep for entries whose UUID is no longer in the container: the
     * ghost path for fault-discarded allocations and for any lifecycle edge
     * where the removal callback did not reach the observer. Queued scans cover
     * the normal cases; this covers the silent ones.
     */
    void reconcile(int currentTick) {
        tick = currentTick;
        for (var uuid : List.copyOf(entries.keySet())) {
            var entry = entries.get(uuid);
            if (entry == null) continue;
            if (containerCraft(uuid) != null) continue;
            if (entry.absentSince < 0 || !orphan(uuid, entry)) scanQueue.add(uuid);
        }
    }

    private ServerSubLevel containerCraft(UUID uuid) {
        var sub = container.getSubLevel(uuid);
        return sub instanceof ServerSubLevel server ? server : null;
    }

    private boolean orphan(UUID uuid, Entry entry) {
        if (entry.absentSince < 0) {
            entry.absentSince = tick;
            var before = entry.state;
            entry.state = State.ABSENT;
            S1Facts.count("orphan.started");
            S1Facts.event("orphan.started", "craft", shortId(uuid), "tick", tick, "from", before.name());
            return false;
        }
        if (tick - entry.absentSince >= ORPHAN_AFTER_TICKS) {
            entries.remove(uuid);
            S1Facts.count("orphan.dropped");
            S1Facts.event("orphan.dropped", "craft", shortId(uuid), "tick", tick,
                "state", entry.state.name(), "hadPositions", entry.positions.size());
            return true;
        }
        return false;
    }

    private void scan(ServerSubLevel craft, CraftKey key, String reason) {
        var entry = entries.get(key.id());
        if (entry == null) return;
        var markers = IsolationRuntime.markers(craft);
        if (!markers.isEmpty()) {
            entry.state = State.PRIVATE;
            entry.positions = Set.copyOf(markers);
            entry.settledAt = tick;
            entry.lastRevalidated = tick;
            entry.deferredReason = "";
            S1Facts.count("publish.private");
            S1Facts.event("publish.private", "craft", shortId(key.id()), "positions", markers.size(),
                "reason", reason, "tick", tick);
            return;
        }
        var coverage = coverage(craft, entry);
        if (entry.state == State.WORLD && coverage != Coverage.FULL) {
            // §4 invalidation: a WORLD claim whose coverage basis is lost by a
            // scan fails closed instead of surviving on the stale basis.
            S1Facts.count("coverage.lost-demote");
            S1Facts.event("coverage.lost-demote", "craft", shortId(key.id()), "coverage", coverage.name(),
                "reason", reason, "tick", tick);
            entry.state = State.UNVERIFIED;
            entry.positions = Set.of();
            entry.deferredReason = "";
            if (!scanQueue.contains(key.id())) scanQueue.add(key.id());
            return;
        }
        boolean guardOk = entry.materializedAt >= 0 && tick - entry.materializedAt >= GUARD_TICKS;
        if (coverage == Coverage.FULL && guardOk) {
            entry.state = State.WORLD;
            entry.positions = Set.of();
            entry.settledAt = tick;
            entry.lastRevalidated = tick;
            entry.deferredReason = "";
            S1Facts.count("publish.world");
            S1Facts.event("publish.world", "craft", shortId(key.id()), "reason", reason,
                "coverage", coverage.name(), "guardDelta", tick - entry.materializedAt, "tick", tick);
            return;
        }
        var deferred = coverage == Coverage.FULL ? "guard" : "coverage-" + coverage.name().toLowerCase(Locale.ROOT);
        S1Facts.count("scan.deferred");
        if (!deferred.equals(entry.deferredReason)) {
            S1Facts.event("scan.deferred", "craft", shortId(key.id()), "reason", deferred,
                "guardDelta", entry.materializedAt < 0 ? -1 : tick - entry.materializedAt, "tick", tick);
            entry.deferredReason = deferred;
        }
        if (!scanQueue.contains(key.id())) scanQueue.add(key.id());
    }

    private enum Coverage { FULL, PARTIAL, UNDETERMINED }

    private Coverage coverage(ServerSubLevel craft, Entry entry) {
        var plot = craft.getPlot();
        var box = plot.getBoundingBox();
        var center = plot.getCenterBlock();
        if (!entry.spaceLogged) {
            entry.spaceLogged = true;
            var loaded = new ArrayList<String>();
            for (var holder : plot.getLoadedChunks()) {
                if (loaded.size() >= 8) { loaded.add("..."); break; }
                loaded.add(holder.getPos().toString());
            }
            S1Facts.event("space.facts", "craft", shortId(craft.getUniqueId()),
                "plotBox", String.valueOf(box),
                "centerChunk", String.valueOf(plot.getCenterChunk()), "centerBlock", center.toString(),
                "loaded", loaded, "boxContainsCenter", box != null && contains(box, center));
        }
        if (box == null || !contains(box, center)) {
            S1Facts.count("coverage.space-undetermined");
            return Coverage.UNDETERMINED;
        }
        var loaded = new HashSet<ChunkPos>();
        for (var holder : plot.getLoadedChunks()) loaded.add(holder.getPos());
        int x0 = Math.floorDiv(box.minX(), 16), x1 = Math.floorDiv(box.maxX(), 16);
        int z0 = Math.floorDiv(box.minZ(), 16), z1 = Math.floorDiv(box.maxZ(), 16);
        long span = (long) (x1 - x0 + 1) * (z1 - z0 + 1);
        if (span > 65536) {
            S1Facts.event("coverage.range-cap", "craft", shortId(craft.getUniqueId()), "span", span);
            return Coverage.PARTIAL;
        }
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++)
            if (!loaded.contains(new ChunkPos(x, z))) {
                S1Facts.count("coverage.partial");
                return Coverage.PARTIAL;
            }
        return Coverage.FULL;
    }

    private static boolean contains(dev.ryanhcode.sable.companion.math.BoundingBox3ic box, BlockPos pos) {
        return box.contains(pos.getX(), pos.getY(), pos.getZ());
    }

    static String shortId(UUID uuid) {
        return uuid == null ? "-" : uuid.toString().substring(0, 8);
    }

    int entryCount() { return entries.size(); }

    Map<String, Object> stateDump() {
        var out = new LinkedHashMap<String, Object>();
        for (var e : entries.entrySet()) {
            out.put(shortId(e.getKey()), Map.of("state", e.getValue().state.name(),
                "positions", e.getValue().positions.size(), "settledAt", e.getValue().settledAt));
        }
        return out;
    }

    static S1Verifier current() { return active; }
}