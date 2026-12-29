package dev.cerdavia.sableserverguard.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

final class PhysicsOverloadPolicyTest {
    @Test
    void parkedSleepingSubLevelScoresZeroAndJammedShipRanksHighest() {
        final var parked = new PhysicsOverloadPolicy.SuspectInput(
                UUID.randomUUID(), "ParkedShip", 0, 80, 0,
                0.0, 0.0, 0, 0.0, 0.0, 0, false, 4096L, false
        );
        final var cruising = new PhysicsOverloadPolicy.SuspectInput(
                UUID.randomUUID(), "CruisingShip", 100, 120, 0,
                5.0, 0.2, 0, 0.0, 0.0, 2, false, 1000L, false
        );
        final var jammed = new PhysicsOverloadPolicy.SuspectInput(
                UUID.randomUUID(), "JammedShip", -400, 70, 680,
                1.2, 18.0, 12, 80.0, 320.0, 4, true, 2048L, false
        );

        assertEquals(0.0D, PhysicsOverloadPolicy.scoreSuspect(parked));
        final double cruisingScore = PhysicsOverloadPolicy.scoreSuspect(cruising);
        final double jammedScore = PhysicsOverloadPolicy.scoreSuspect(jammed);
        assertTrue(cruisingScore > 0.0D);
        assertTrue(jammedScore > cruisingScore * 5.0D, "Expected jammed ship to heavily outrank cruising ship");
        assertTrue(jammedScore >= PhysicsOverloadPolicy.MIN_AUTO_FREEZE_SCORE);
    }

    @Test
    void escalatesThroughAllTiersAndRecoversSmoothlyWithHysteresis() {
        final var tracker = new PhysicsOverloadPolicy.DimensionTracker();
        final double alertMs = 12.0D;
        final double protectMs = 18.0D;
        final int sustain = 10;
        final int maxDiv = 4;

        // Brief 3-tick spike must NOT trigger escalation
        for (int i = 0; i < 3; i++) {
            tracker.recordMeasuredStep(30.0D, alertMs, protectMs, sustain, maxDiv);
        }
        assertEquals(PhysicsOverloadPolicy.Tier.NORMAL, tracker.tier());
        assertEquals(2, tracker.effectiveSubsteps(2));
        assertFalse(tracker.shouldSkipThisTick(maxDiv));

        // Sustained 45ms/t overload escalates NORMAL -> SUBSTEP_REDUCED -> PROTECT_HALF -> PROTECT_QUARTER
        boolean sawSubstepReduced = false;
        boolean sawProtectHalf = false;
        boolean sawProtectQuarter = false;
        boolean sawAutoFreeze = false;
        for (int i = 0; i < 60; i++) {
            final var dec = tracker.recordMeasuredStep(45.0D, alertMs, protectMs, sustain, maxDiv);
            if (dec.currentTier() == PhysicsOverloadPolicy.Tier.SUBSTEP_REDUCED) {
                sawSubstepReduced = true;
            }
            if (dec.currentTier() == PhysicsOverloadPolicy.Tier.PROTECT_HALF) {
                sawProtectHalf = true;
            }
            if (dec.currentTier() == PhysicsOverloadPolicy.Tier.PROTECT_QUARTER) {
                sawProtectQuarter = true;
            }
            if (dec.shouldAutoFreeze()) {
                sawAutoFreeze = true;
            }
        }
        assertTrue(sawSubstepReduced);
        assertTrue(sawProtectHalf);
        assertTrue(sawProtectQuarter);
        assertTrue(sawAutoFreeze);
        assertEquals(PhysicsOverloadPolicy.Tier.PROTECT_QUARTER, tracker.tier());
        assertEquals(1, tracker.effectiveSubsteps(2));

        // Verify 1/4x pacing runs exactly 1 of every 4 ticks
        int ran = 0;
        int skipped = 0;
        for (int i = 0; i < 16; i++) {
            if (tracker.shouldSkipThisTick(maxDiv)) {
                skipped++;
            } else {
                ran++;
            }
        }
        assertEquals(4, ran);
        assertEquals(12, skipped);

        // Once jammed contraption is unloaded/fixed (1.5 ms/t), recovers cleanly back to NORMAL
        boolean recoveredToNormal = false;
        for (int i = 0; i < 80; i++) {
            final var dec = tracker.recordMeasuredStep(1.5D, alertMs, protectMs, sustain, maxDiv);
            if (dec.recovered() && dec.currentTier() == PhysicsOverloadPolicy.Tier.NORMAL) {
                recoveredToNormal = true;
                break;
            }
        }
        assertTrue(recoveredToNormal);
        assertEquals(PhysicsOverloadPolicy.Tier.NORMAL, tracker.tier());
        assertEquals(2, tracker.effectiveSubsteps(2));
    }

    @Test
    void maxDivisorOneDisablesStepSkippingWhileKeepingSubstepDrop() {
        final var tracker = new PhysicsOverloadPolicy.DimensionTracker();
        for (int i = 0; i < 50; i++) {
            tracker.recordMeasuredStep(40.0D, 12.0D, 18.0D, 10, 1);
        }
        assertEquals(PhysicsOverloadPolicy.Tier.PROTECT_HALF, tracker.tier());
        assertEquals(1, tracker.effectiveSubsteps(2));
        for (int i = 0; i < 10; i++) {
            assertFalse(tracker.shouldSkipThisTick(1));
        }
    }
}
