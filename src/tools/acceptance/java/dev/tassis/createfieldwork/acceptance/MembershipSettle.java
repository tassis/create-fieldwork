package dev.tassis.createfieldwork.acceptance;

import dev.tassis.createfieldwork.isolator.state.CraftKey;
import dev.tassis.createfieldwork.isolator.state.VerifiedMembership;
import dev.tassis.createfieldwork.platform.FieldworkServerState;

/**
 * Driver-side settle for the S2-B verified-membership flip (design §10): the
 * production postTick wiring runs on real server ticks, while acceptance
 * drivers query synchronously inside one tick, so a freshly assembled or
 * marker-mutated craft stays UNVERIFIED and {@code answer()} returns PENDING.
 * This repeatedly advances only the membership scan loop — no transition,
 * visual or controller side effects — until the key publishes WORLD or
 * PRIVATE. Exhaustion fails loudly instead of silently weakening an
 * assertion; a real server would have ticked between these driver steps.
 */
final class MembershipSettle {
    /** Absorbs one 200-tick coverage backoff plus guard ticks; exhaustion is a driver bug. */
    private static final int CAP = 220;
    private MembershipSettle() {}

    static void settle(FieldworkServerState state, CraftKey key) {
        var membership = state.membership();
        if (!membership.begun()) return; // the flip is inactive; the eager registry answers
        membership.answer(key); // materialize the scan when no observer event arrived
        for (int i = 0; i < CAP; i++) {
            var settled = membership.stateOf(key);
            if (settled == VerifiedMembership.State.WORLD || settled == VerifiedMembership.State.PRIVATE) return;
            membership.postTick();
        }
        throw new AssertionError("membership settle exhausted for " + key + ", still " + membership.stateOf(key));
    }
}