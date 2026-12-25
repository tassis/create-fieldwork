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
 * S0 fact collector. The driver stages probe operations; trace mixins and the
 * observer recorder tag every observed event with the current stage. A stage
 * tag therefore proves an event fired synchronously inside that call. Dumps
 * once to s0-facts.json in the run directory.
 */
public final class S0Probe {
    public static volatile String stage = "init";

    private static final List<Map<String, Object>> EVENTS = new ArrayList<>();
    private static final Map<String, Long> COUNTERS = new LinkedHashMap<>();
    private static final int EVENT_CAP = 4000;

    private S0Probe() {}

    public static void event(String kind, Object... keyValues) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("stage", stage);
        entry.put("kind", kind);
        for (int i = 0; i + 1 < keyValues.length; i += 2) entry.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        entry.put("thread", Thread.currentThread().getName());
        synchronized (EVENTS) {
            if (EVENTS.size() < EVENT_CAP) EVENTS.add(entry);
        }
    }

    public static void count(String key) {
        synchronized (COUNTERS) { COUNTERS.merge(key, 1L, Long::sum); }
    }

    /** True when a Sable frame appears in the closest stack frames of the caller. */
    public static boolean sableFrames() {
        StackTraceElement[] stack = new Throwable().getStackTrace();
        for (int i = 0; i < Math.min(stack.length, 48); i++) {
            if (stack[i].getClassName().startsWith("dev.ryanhcode.sable")) return true;
        }
        return false;
    }

    /** Distinct Sable frame signatures, for locating call sites (e.g. observer tick). */
    public static List<String> sableFrameSignatures(int limit) {
        List<String> out = new ArrayList<>();
        StackTraceElement[] stack = new Throwable().getStackTrace();
        for (int i = 0; i < stack.length && out.size() < limit; i++) {
            String cls = stack[i].getClassName();
            if (cls.startsWith("dev.ryanhcode.sable")) {
                String signature = cls.substring(cls.lastIndexOf('.') + 1) + "." + stack[i].getMethodName();
                if (!out.contains(signature)) out.add(signature);
            }
        }
        return out;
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
            Files.writeString(Path.of("s0-facts.json"), new GsonBuilder().setPrettyPrinting().create().toJson(result));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
