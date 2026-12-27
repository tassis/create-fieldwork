package dev.tassis.createfieldwork.acceptance;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.platform.FieldworkServerState;
import dev.tassis.createfieldwork.platform.FieldworkStateAccess;
import dev.tassis.createfieldwork.wireless.scope.Scope;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Driver only: all authorization, membership and isolator behavior is supplied by main. */
@Mod("fieldwork_acceptance")
public final class AcceptanceSuite {
    private MinecraftServer server;
    private FieldworkServerState state;
    private int ticks;
    private boolean finished;
    private boolean coreDone;
    private RestartAcceptance restart;
    private RadioMoveAcceptance radio;
    private SplitAcceptance split;
    private BindingPersistenceAcceptance bindingPersistence;
    private ScribingTableAcceptance scribing;
    private S0ProbeAcceptance s0;
    private TransitionAcceptance transition;
    private TransitionAcceptance independent;
    private PackedAcceptance packed;
    private RevalidateAcceptance revalidate;
    private final List<Map<String, Object>> assertions = new ArrayList<>();
    private final String phase = System.getProperty("fieldwork.acceptance.phase", "core");

    public AcceptanceSuite() {
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::stopped);
    }

    private void started(ServerStartedEvent event) {
        server = event.getServer();
        if (phase.equals("split")) {
            radio = new RadioMoveAcceptance(server.overworld(), this::check);
            split = new SplitAcceptance(server.overworld(), this::check);
        }
        if (phase.equals("seed") || phase.equals("reload")) restart = new RestartAcceptance(server.overworld(), this::check, phase);
        if (phase.equals("binding-seed") || phase.equals("binding-reload")) bindingPersistence = new BindingPersistenceAcceptance(server.overworld(), this::check, phase);
        if (phase.equals("scribing") || phase.equals("scribing-reload"))
            scribing = new ScribingTableAcceptance(server.overworld(), this::check, phase.equals("scribing-reload"));
        if (phase.equals("packed")) packed = new PackedAcceptance(server.overworld(), this::check);
        if (phase.equals("s0")) s0 = new S0ProbeAcceptance(server.overworld(), this::check);
        if (phase.equals("revalidate")) revalidate = new RevalidateAcceptance(server.overworld(), this::check);
    }

    private void tick(ServerTickEvent.Post event) {
        if (finished || ++ticks < 20) return;
        Throwable failure = null;
        try {
            if (!coreDone) { core(); coreDone = true; }
            if (restart != null && !restart.tick(ticks)) return;
            if (bindingPersistence != null && !bindingPersistence.tick(ticks)) return;
            if (scribing != null && !scribing.tick(ticks)) return;
            if (s0 != null && !s0.tick(ticks)) return;
            if (revalidate != null && !revalidate.tick(ticks)) return;
            if (phase.equals("retry")) {
                if (ticks == 20) {
                    transition = new TransitionAcceptance(server.overworld(), this::check, 9);
                    independent = new TransitionAcceptance(server.overworld(), this::check, 0);
                }
                transition.retryTick(ticks - 20, true);
                independent.retryTick(ticks - 20, false);
                if (ticks < 58) return;
            }
            if (phase.equals("transitions")) {
                if (ticks == 20 || ticks == 48) transition = new TransitionAcceptance(server.overworld(), this::check, ticks == 20 ? 0 : 9);
                transition.tick((ticks - 20) % 28);
                if (ticks < 75) return;
            }
            if (phase.equals("network")) {
                new NetworkAcceptance(server.overworld(), this::check).run();
                new ControllerAcceptance(server.overworld(), this::check).run();
                new DualMarkerAcceptance(server.overworld(), this::check).run();
            }
            if (phase.equals("lifecycle")) {
                PresenceCheckAcceptance.run(server.overworld(), this::check);
                new LifecycleAcceptance(server.overworld(), this::check).run();
            }
            if (radio != null) {
                if (ticks == 20 && split != null) split.run();
                if (ticks < 60) {
                    radio.tick(ticks);
                    return;
                }
            }
            if (packed != null && !packed.tick(ticks)) return;
            if (phase.equals("refresh")) new ScopedRefreshAcceptance(server.overworld(), this::check).run();
            if (phase.equals("movement")) new ControllerMovementAcceptance(server.overworld(), this::check).run();
            if (phase.equals("controller-work")) new ControllerWorkAcceptance(server.overworld(), this::check).run();
            if (phase.equals("controller-index")) new ControllerIndexAcceptance(server.overworld(), this::check).run();
            if (phase.equals("binding")) new BindingAcceptance(server.overworld(), this::check).run();
            if (phase.equals("binding-reset")) new ControllerResetAcceptance(server.overworld(), this::check).run();
            if (phase.equals("schematic")) new SchematicAcceptance(server.overworld(), this::check).run();
        } catch (Throwable error) { failure = error; }
        finished = true;
        var result = new LinkedHashMap<String, Object>();
        result.put("timestamp", Instant.now().toString());
        result.put("phase", phase);
        result.put("status", failure == null ? "passed" : "failed");
        if (failure != null) {
            result.put("failure", failure.toString());
            LogUtils.getLogger().error("FIELDWORK MAIN ACCEPTANCE FAILED", failure);
        }
        result.put("assertions", assertions);
        try {
            String json = new GsonBuilder().setPrettyPrinting().create().toJson(result);
            Files.writeString(Path.of("result.json"), json);
            Files.writeString(Path.of("result-" + phase + ".json"), json);
        }
        catch (Exception error) { throw new IllegalStateException(error); }
        finally { server.halt(false); }
    }

    private void core() {
        check("research behavior mod is not loaded", !ModList.get().isLoaded("fieldwork_probe"));
        check("server instance implements main holder", server instanceof FieldworkStateAccess);
        state = FieldworkStateAccess.get(server);
        check("same server owns stable state instance", state == FieldworkStateAccess.get(server));
        check("membership begun after server start", state.membership().begun());
        // Deny-when-unknown (N1): an unseen craft key answers PENDING without
        // mutating any published state, now that membership is the sole authority.
        check("unknown craft answers pending",
            state.membership().answer(new CraftKey(Level.OVERWORLD, UUID.randomUUID())) == Scope.PENDING);
        check("state exposes a stable session", state.session() != null);
    }

    private void stopped(ServerStoppedEvent event) {
        if (state == null) return;
        try { state.membership(); }
        catch (IllegalStateException expected) {
            if (!expected.getMessage().equals("Fieldwork server session is closed")) throw expected;
            try { Files.writeString(Path.of("state-closed.txt"), "main server state closed after normal save\n"); }
            catch (Exception error) { throw new IllegalStateException(error); }
            return;
        }
        throw new AssertionError("Main server state was not closed");
    }

    private void check(String name, boolean passed) {
        assertions.add(Map.of("name", name, "passed", passed));
        if (!passed) throw new AssertionError(name);
    }
}
