package dev.tassis.createfieldwork.acceptance;

import com.google.gson.GsonBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * S1 shadow-reconcile fact collector (docs/design/verified-membership.md
 * section 10). The driver stages lifecycle operations; the lazy verifier and
 * its observer/marker hooks tag every observed event with the current stage.
 * A stage tag therefore proves an event fired synchronously inside that call.
 * Dumps once to a phase-named facts file (s1-facts.json, s2-facts.json, ...)
 * in the run directory. Read-only with respect to production state: nothing
 * here writes the eager registry.
 */
public final class S1Facts {
    public static volatile String stage = "init";

    private static final List<Map<String, Object>> EVENTS = new ArrayList<>();
    private static final Map<String, Long> COUNTERS = new LinkedHashMap<>();
    private static final int EVENT_CAP = 6000;

    private S1Facts() {}

    public static void event(String kind, Object... keyValues) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("stage", stage);
        entry.put("kind", kind);
        for (int i = 0; i + 1 < keyValues.length; i += 2) entry.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        synchronized (EVENTS) {
            if (EVENTS.size() < EVENT_CAP) EVENTS.add(entry);
        }
    }

    public static void count(String key) {
        synchronized (COUNTERS) { COUNTERS.merge(key, 1L, Long::sum); }
    }

    public static long counter(String key) {
        synchronized (COUNTERS) { return COUNTERS.getOrDefault(key, 0L); }
    }

    public static void dump() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("timestamp", Instant.now().toString());
        result.put("phase", System.getProperty("fieldwork.acceptance.phase", ""));
        Map<String, Long> counters;
        List<Map<String, Object>> events;
        synchronized (COUNTERS) { counters = new LinkedHashMap<>(COUNTERS); }
        synchronized (EVENTS) { events = new ArrayList<>(EVENTS); }
        result.put("counters", counters);
        result.put("events", events);
        try {
            // Phase-aware name: the s1 and s2 drivers share this collector but
            // must not overwrite each other's evidence in the shared run dir.
            String phase = System.getProperty("fieldwork.acceptance.phase", "s1");
            Files.writeString(Path.of(phase + "-facts.json"), new GsonBuilder().setPrettyPrinting().create().toJson(result));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}