package dev.tassis.createfieldwork.platform;

import dev.tassis.createfieldwork.isolator.binding.BindingRevocations;
import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.isolator.state.MarkerPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R1: the registry is gone; the verified-membership cache is the sole scope
 * authority and its scan loop needs a live server, so unit coverage focuses on
 * the state lifecycle guarantees that remain testable without one: fail-closed
 * membership before begin, position immutability, per-server isolation, epoch
 * tracking, close semantics and owner-thread enforcement.
 */
class FieldworkServerStateTest {
    private final Thread owner = Thread.currentThread();
    private final CraftKey a = new CraftKey(Level.OVERWORLD, UUID.fromString("00000000-0000-0000-0000-000000000001"));

    private FieldworkServerState state() {
        return new FieldworkServerState(() -> {
            if (Thread.currentThread() != owner) throw new IllegalStateException("wrong thread");
        });
    }

    @Test void membershipFailsClosedWithoutServerOrBegin() {
        var state = state();
        var membership = state.membership();
        assertFalse(membership.begun());
        assertEquals(0, membership.entryCount());
        assertTrue(membership.stateDump().isEmpty());
        // Materializing an unseen craft requires the runtime server; without one
        // the query fails closed instead of answering WORLD (N1/N7).
        assertThrows(IllegalStateException.class, () -> membership.answer(a));
        assertEquals(0, membership.entryCount());
    }

    @Test void markerPositionCopiesMutableBlockPos() {
        var mutable = new BlockPos.MutableBlockPos(1, 2, 3);
        var position = new MarkerPosition(Level.OVERWORLD, mutable);
        mutable.set(9, 9, 9);
        assertEquals(new BlockPos(1, 2, 3), position.pos());
        assertEquals(Level.OVERWORLD, position.dimension());
    }

    @Test void visibilityEpochTracksInvalidationOnly() {
        var state = state();
        assertEquals(0, state.visibilityEpoch());
        state.invalidateVisibility();
        assertEquals(1, state.visibilityEpoch());
        state.invalidateVisibility();
        assertEquals(2, state.visibilityEpoch());
    }

    @Test void serverInstancesKeepSeparateState() {
        var one = state(); var two = state();
        one.invalidateVisibility();
        assertNotEquals(one.session(), two.session());
        assertEquals(1, one.visibilityEpoch());
        assertEquals(0, two.visibilityEpoch());
        one.close();
        assertThrows(IllegalStateException.class, one::membership);
        assertDoesNotThrow(two::session);
    }

    @Test void closingIsIdempotentAndInvalidatesAccessors() {
        var one = state();
        one.close();
        one.close(); // idempotent
        assertThrows(IllegalStateException.class, one::membership);
        assertThrows(IllegalStateException.class, one::refresh);
        assertThrows(IllegalStateException.class, one::controllers);
        assertThrows(IllegalStateException.class, one::bindings);
    }

    @Test void everyAccessorRequiresTheOwnerThread() throws InterruptedException {
        var state = state();
        var failure = new AtomicReference<Throwable>();
        Thread other = new Thread(() -> {
            try {
                assertThrows(IllegalStateException.class, state::session);
                assertThrows(IllegalStateException.class, state::visibilityEpoch);
                assertThrows(IllegalStateException.class, state::invalidateVisibility);
                assertThrows(IllegalStateException.class, state::membership);
                assertThrows(IllegalStateException.class, state::publications);
                assertThrows(IllegalStateException.class, state::visuals);
                assertThrows(IllegalStateException.class, state::refresh);
                assertThrows(IllegalStateException.class, state::controllers);
                assertThrows(IllegalStateException.class, state::bindings);
                assertThrows(IllegalStateException.class, state::close);
            } catch (Throwable error) { failure.set(error); }
        });
        other.start(); other.join();
        if (failure.get() != null) throw new AssertionError(failure.get());
        assertEquals(0, state.visibilityEpoch());
        assertDoesNotThrow(state::visibilityEpoch);
    }

    @Test void escapedBindingLedgerRetainsOwnerThreadAndCloseChecks() throws InterruptedException {
        var state = state(); var ledger = new BindingRevocations(); ledger.attach(state);
        var id = ledger.issue(); var failure = new AtomicReference<Throwable>();
        var other = new Thread(() -> {
            try {
                assertThrows(IllegalStateException.class, ledger::healthy);
                assertThrows(IllegalStateException.class, ledger::issue);
                assertThrows(IllegalStateException.class, () -> ledger.generation(id));
                assertThrows(IllegalStateException.class, () -> ledger.permits(id, 0));
                assertThrows(IllegalStateException.class, () -> ledger.revoke(id));
                assertThrows(IllegalStateException.class, () -> ledger.save(new net.minecraft.nbt.CompoundTag(), null));
            } catch (Throwable error) { failure.set(error); }
        });
        other.start(); other.join(); if (failure.get() != null) throw new AssertionError(failure.get());
        state.close(); assertThrows(IllegalStateException.class, () -> ledger.generation(id));
        assertThrows(IllegalStateException.class, ledger::issue);
    }
    @Test void bindingLedgerCannotAttachToAnotherServerSession() {
        var ledger = new BindingRevocations(); ledger.attach(state());
        assertThrows(IllegalStateException.class, () -> ledger.attach(state()));
    }
}