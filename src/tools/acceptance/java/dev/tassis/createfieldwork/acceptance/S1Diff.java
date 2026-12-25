package dev.tassis.createfieldwork.acceptance;

import dev.tassis.createfieldwork.wireless.scope.Scope;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * S1 divergence tracker (docs/design/verified-membership.md section 10).
 * Classifies each eager-vs-lazy scope sample: lazy WORLD while eager is not
 * WORLD is a dangerous-direction divergence (leak candidate, violates N1/N5);
 * every other disagreement is safe-direction (over-isolation or transient
 * deny). Open divergences heal when a later sample agrees; the exit
 * assertions require zero open and zero unbounded dangerous divergences.
 */
final class S1Diff {
    enum Direction { AGREE, DANGEROUS, SAFE }

    private record Open(Direction direction, int firstTick, String stage, String eager, String lazy, int count) {}

    private final Map<UUID, Open> open = new HashMap<>();
    private int samples;
    private int dangerousOpens;
    private int safeOpens;
    private int heals;
    private int directionChanges;
    private int maxDangerousHealTicks = -1;
    private int maxSafeHealTicks = -1;

    void sample(UUID uuid, Scope eager, Scope lazy, int tick, String stage) {
        samples++;
        var direction = classify(eager, lazy);
        var current = open.get(uuid);
        if (direction == Direction.AGREE) {
            if (current == null) {
                S1Facts.count("sample.agree");
                return;
            }
            open.remove(uuid);
            heals++;
            int healed = tick - current.firstTick();
            if (current.direction() == Direction.DANGEROUS) maxDangerousHealTicks = Math.max(maxDangerousHealTicks, healed);
            else maxSafeHealTicks = Math.max(maxSafeHealTicks, healed);
            S1Facts.count("divergence.healed");
            S1Facts.event("divergence.healed", "craft", S1Verifier.shortId(uuid),
                "direction", current.direction().name(), "firstTick", current.firstTick(),
                "healedAtTick", tick, "selfHealTicks", healed, "openSamples", current.count(),
                "eager", current.eager(), "lazy", current.lazy(), "stage", current.stage());
            return;
        }
        if (current != null && current.direction() == direction) {
            open.put(uuid, new Open(direction, current.firstTick(), current.stage(),
                label(eager), label(lazy), current.count() + 1));
            S1Facts.count(direction == Direction.DANGEROUS ? "sample.dangerous-persistent" : "sample.safe-persistent");
            return;
        }
        if (current != null) {
            directionChanges++;
            S1Facts.event("divergence.direction-changed", "craft", S1Verifier.shortId(uuid),
                "from", current.direction().name(), "to", direction.name(),
                "eager", label(eager), "lazy", label(lazy), "tick", tick, "stage", stage);
        }
        if (direction == Direction.DANGEROUS) dangerousOpens++;
        else safeOpens++;
        open.put(uuid, new Open(direction, tick, stage, label(eager), label(lazy), 1));
        S1Facts.count(direction == Direction.DANGEROUS ? "divergence.dangerous-open" : "divergence.safe-open");
        S1Facts.event("divergence.open", "craft", S1Verifier.shortId(uuid), "direction", direction.name(),
            "firstTick", tick, "stage", stage, "eager", label(eager), "lazy", label(lazy));
    }

    static Direction classify(Scope eager, Scope lazy) {
        if (eager.equals(lazy)) return Direction.AGREE;
        if (lazy == Scope.WORLD) return Direction.DANGEROUS;
        return Direction.SAFE;
    }

    static String label(Scope scope) {
        if (scope == Scope.WORLD) return "WORLD";
        if (scope == Scope.PENDING) return "PENDING";
        return "PRIVATE";
    }

    List<Open> unresolved() { return List.copyOf(open.values()); }

    int maxDangerousHealTicks() { return maxDangerousHealTicks; }

    Map<String, Object> summary() {
        var out = new LinkedHashMap<String, Object>();
        out.put("samples", samples);
        out.put("dangerousOpens", dangerousOpens);
        out.put("safeOpens", safeOpens);
        out.put("heals", heals);
        out.put("directionChanges", directionChanges);
        out.put("openUnresolved", open.size());
        out.put("maxDangerousHealTicks", maxDangerousHealTicks);
        out.put("maxSafeHealTicks", maxSafeHealTicks);
        var unresolved = new ArrayList<Map<String, Object>>();
        for (var entry : open.entrySet())
            unresolved.add(Map.of("craft", S1Verifier.shortId(entry.getKey()),
                "direction", entry.getValue().direction().name(),
                "firstTick", entry.getValue().firstTick(), "eager", entry.getValue().eager(),
                "lazy", entry.getValue().lazy(), "count", entry.getValue().count()));
        out.put("unresolvedDetail", unresolved);
        return out;
    }
}