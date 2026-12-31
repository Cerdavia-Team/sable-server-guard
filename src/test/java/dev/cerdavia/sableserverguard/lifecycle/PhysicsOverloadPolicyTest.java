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

    @Test
    void substepReducedDoesNotPingPongWhenHalvedDurationStillExceedsRecoveryBudget() {
        final var tracker = new PhysicsOverloadPolicy.DimensionTracker();
        final double alertMs = 12.0D;
        final double protectMs = 18.0D;
        final int sustain = 40;
        final int maxDiv = 4;

        // Reproduce production ping-pong scenario: steady 13.6 ms/t at 2 substeps (6.8 ms/substep).
        // Previously, dropping to 1 substep halved raw elapsedMs to 6.8 ms (< 12.0 * 0.65 = 7.8 ms),
        // causing immediate false recovery to NORMAL and perpetual 4-second oscillation.
        int escalations = 0;
        int recoveries = 0;
        for (int tick = 0; tick < 600; tick++) {
            final int applied = tracker.effectiveSubsteps(2);
            final double stepMs = applied == 2 ? 13.6D : 6.8D;
            final var dec = tracker.recordMeasuredStep(stepMs, 2, applied, alertMs, protectMs, sustain, maxDiv);
            if (dec.escalated()) {
                escalations++;
            }
            if (dec.recovered()) {
                recoveries++;
            }
        }
        assertEquals(1, escalations, "Expected exactly one escalation with zero ping-pong cycles");
        assertEquals(0, recoveries, "Must not falsely recover while 2-substep normalized load is still 13.6 ms");
        assertEquals(PhysicsOverloadPolicy.Tier.SUBSTEP_REDUCED, tracker.tier());

        // Once the underlying physics load genuinely drops to 3.0 ms/substep (6.0 ms normalized < 7.8 ms),
        // it holds dwell/recovery cleanly and recovers back to NORMAL without re-triggering.
        boolean recovered = false;
        for (int tick = 0; tick < 120; tick++) {
            final int applied = tracker.effectiveSubsteps(2);
            final double stepMs = applied == 2 ? 6.0D : 3.0D;
            final var dec = tracker.recordMeasuredStep(stepMs, 2, applied, alertMs, protectMs, sustain, maxDiv);
            if (dec.recovered() && dec.currentTier() == PhysicsOverloadPolicy.Tier.NORMAL) {
                recovered = true;
                break;
            }
        }
        assertTrue(recovered, "Expected clean recovery once normalized load drops below recovery ratio");
        assertEquals(PhysicsOverloadPolicy.Tier.NORMAL, tracker.tier());
        assertEquals(2, tracker.effectiveSubsteps(2));
    }

    @Test
    void alertCooldownMutesRepeatedTierOneReentryWhilePassingHigherTierEscalation() {
        final var tracker = new PhysicsOverloadPolicy.DimensionTracker();

        // First Tier-1 escalation emits both watchdog alert and OP chat alert
        assertTrue(tracker.shouldEmitWatchdogAlert(1000L, PhysicsOverloadPolicy.Tier.SUBSTEP_REDUCED, true, 200L));
        assertTrue(tracker.shouldNotifyOps(1000L, PhysicsOverloadPolicy.Tier.SUBSTEP_REDUCED, true, 600L));

        // Repeated Tier-1 re-entry 80 ticks (4s) later must be rate-limited (no OP spam)
        assertFalse(tracker.shouldEmitWatchdogAlert(1080L, PhysicsOverloadPolicy.Tier.SUBSTEP_REDUCED, true, 200L));
        assertFalse(tracker.shouldNotifyOps(1080L, PhysicsOverloadPolicy.Tier.SUBSTEP_REDUCED, true, 600L));

        // Escalation to a strictly higher tier (PROTECT_HALF) passes immediately despite cooldown
        assertTrue(tracker.shouldEmitWatchdogAlert(1100L, PhysicsOverloadPolicy.Tier.PROTECT_HALF, true, 200L));
        assertTrue(tracker.shouldNotifyOps(1100L, PhysicsOverloadPolicy.Tier.PROTECT_HALF, true, 600L));

        // Non-escalating tick never notifies OPs
        assertFalse(tracker.shouldNotifyOps(2000L, PhysicsOverloadPolicy.Tier.PROTECT_HALF, false, 600L));

        // Fresh Tier-1 escalation after full 600-tick cooldown notifies OPs again
        assertTrue(tracker.shouldEmitWatchdogAlert(1800L, PhysicsOverloadPolicy.Tier.SUBSTEP_REDUCED, true, 200L));
        assertTrue(tracker.shouldNotifyOps(1800L, PhysicsOverloadPolicy.Tier.SUBSTEP_REDUCED, true, 600L));
    }

    @Test
    void stationaryJamPolicyTriggersAfterSustainAndIgnoresMovingOrForcedShips() {
        assertTrue(PhysicsOverloadPolicy.isStationaryJamSample(0.0, 0.0, 0, 32, 32, false));
        assertTrue(PhysicsOverloadPolicy.isStationaryJamSample(0.04, 0.04, 0, 100, 32, false));
        // Below collision threshold, moving, rotating, active force groups, or already frozen -> never stationary jam
        assertFalse(PhysicsOverloadPolicy.isStationaryJamSample(0.0, 0.0, 0, 31, 32, false));
        assertFalse(PhysicsOverloadPolicy.isStationaryJamSample(0.10, 0.0, 0, 100, 32, false));
        assertFalse(PhysicsOverloadPolicy.isStationaryJamSample(0.0, 0.10, 0, 100, 32, false));
        assertFalse(PhysicsOverloadPolicy.isStationaryJamSample(0.0, 0.0, 1, 100, 32, false));
        assertFalse(PhysicsOverloadPolicy.isStationaryJamSample(0.0, 0.0, 0, 100, 32, true));

        final var tracker = new PhysicsOverloadPolicy.StationaryJamTracker();
        final UUID idA = UUID.randomUUID();
        final UUID idB = UUID.randomUUID();

        // 59 ticks does not trigger yet; 60th triggers and resets streak
        for (int t = 1; t <= 59; t++) {
            assertFalse(tracker.recordSample(idA, true, 60));
            assertEquals(t, tracker.streakOf(idA));
        }
        assertTrue(tracker.recordSample(idA, true, 60));
        assertEquals(0, tracker.streakOf(idA));

        // Any non-jamming tick resets streak cleanly
        assertFalse(tracker.recordSample(idB, true, 10));
        assertFalse(tracker.recordSample(idB, true, 10));
        assertEquals(2, tracker.streakOf(idB));
        assertFalse(tracker.recordSample(idB, false, 10));
        assertEquals(0, tracker.streakOf(idB));

        // retainOnly evicts unloaded sub-level UUIDs
        tracker.recordSample(idA, true, 60);
        tracker.recordSample(idB, true, 60);
        tracker.retainOnly(java.util.Set.of(idA));
        assertEquals(1, tracker.streakOf(idA));
        assertEquals(0, tracker.streakOf(idB));
    }

    @Test
    void unmannedPoweredJamPolicyRequiresActiveForcesHighCollisionsAndNoNearbyPlayer() {
        assertTrue(PhysicsOverloadPolicy.isUnmannedPoweredJamSample(0.0, 0.0, 4, 32, 32, false, false));
        assertTrue(PhysicsOverloadPolicy.isUnmannedPoweredJamSample(0.04, 0.04, 1, 96, 32, false, false));
        // Any nearby player, zero force groups (handled by stationaryJam), low collisions, moving, or frozen -> false
        assertFalse(PhysicsOverloadPolicy.isUnmannedPoweredJamSample(0.0, 0.0, 4, 96, 32, true, false));
        assertFalse(PhysicsOverloadPolicy.isUnmannedPoweredJamSample(0.0, 0.0, 0, 96, 32, false, false));
        assertFalse(PhysicsOverloadPolicy.isUnmannedPoweredJamSample(0.0, 0.0, 4, 31, 32, false, false));
        assertFalse(PhysicsOverloadPolicy.isUnmannedPoweredJamSample(0.10, 0.0, 4, 96, 32, false, false));
        assertFalse(PhysicsOverloadPolicy.isUnmannedPoweredJamSample(0.0, 0.10, 4, 96, 32, false, false));
        assertFalse(PhysicsOverloadPolicy.isUnmannedPoweredJamSample(0.0, 0.0, 4, 96, 32, false, true));
    }

    @Test
    void physicsSubstepTrackerAdvancesMonotonically() {
        PhysicsSubstepTracker.resetForTests();
        assertEquals(0L, PhysicsSubstepTracker.currentPhysicsTickSeq());
        assertEquals(1L, PhysicsSubstepTracker.beginPhysicsTick());
        assertEquals(1L, PhysicsSubstepTracker.currentPhysicsTickSeq());
        assertEquals(2L, PhysicsSubstepTracker.beginPhysicsTick());
        assertEquals(2L, PhysicsSubstepTracker.currentPhysicsTickSeq());
    }
}
