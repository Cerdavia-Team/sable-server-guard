package dev.cerdavia.sableserverguard.lifecycle;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure, Minecraft-free state machine and suspect scoring policy for the Sable Physics Watchdog.
 *
 * <p>Protects the server from a single jammed, interpenetrating, or motor-locked sub-level
 * pinning {@code Rapier3D.step()} at 40-50+ ms/tick via three progressive, non-destructive tiers:
 * <ol>
 *   <li>{@link Tier#SUBSTEP_REDUCED}: drops effective substeps from 2 to 1 (20 Hz, halving Rapier CPU)
 *       and emits culprit alerts.</li>
 *   <li>{@link Tier#PROTECT_HALF}: keeps 1 substep, soft-freezes top jammed suspect sub-levels,
 *       and paces physics to 1/2x ticks if native solver time remains above budget.</li>
 *   <li>{@link Tier#PROTECT_QUARTER}: paces physics to {@code 1/maxDivisor} ticks (default 1/4x = 5 Hz)
 *       so even a catastrophically jammed native Rapier constraint island cannot drag server TPS below 20.</li>
 * </ol>
 */
public final class PhysicsOverloadPolicy {
    public static final double EMA_ALPHA = 0.15D;
    public static final double RECOVERY_RATIO = 0.65D;
    public static final double SEVERE_PROTECT_MULTIPLIER = 1.35D;
    public static final double MIN_AUTO_FREEZE_SCORE = 12.0D;
    public static final double STATIONARY_JAM_MAX_LINEAR_SPEED = 0.05D;
    public static final double STATIONARY_JAM_MAX_ANGULAR_SPEED = 0.05D;

    private PhysicsOverloadPolicy() {
    }

    public enum Tier {
        NORMAL(0, 1),
        SUBSTEP_REDUCED(1, 1),
        PROTECT_HALF(2, 2),
        PROTECT_QUARTER(3, 4);

        private final int level;
        private final int baseDivisor;

        Tier(final int level, final int baseDivisor) {
            this.level = level;
            this.baseDivisor = baseDivisor;
        }

        public int level() {
            return this.level;
        }

        public int effectiveDivisor(final int maxDivisor) {
            final int clampedMax = Math.max(1, maxDivisor);
            if (this == NORMAL || this == SUBSTEP_REDUCED) {
                return 1;
            }
            if (this == PROTECT_HALF) {
                return Math.min(2, clampedMax);
            }
            return clampedMax;
        }
    }

    public record SuspectInput(
            UUID uuid,
            String name,
            double x,
            double y,
            double z,
            double linearSpeed,
            double angularSpeed,
            int collisionCount,
            double maxImpulse,
            double impulseSum,
            int activeForceGroups,
            boolean overlappingOtherSubLevel,
            long boundsVolume,
            boolean alreadyFrozen
    ) {
    }

    public record StepDecision(
            Tier previousTier,
            Tier currentTier,
            double emaMs,
            boolean escalated,
            boolean recovered,
            boolean shouldAlert,
            boolean shouldAutoFreeze
    ) {
    }

    /**
     * Computes a deterministic culprit score for a loaded sub-level.
     * Completely stationary, non-colliding, non-overlapping, zero-force sub-levels always score 0.0
     * so peacefully parked ships are never falsely blamed or frozen.
     */
    public static double scoreSuspect(final SuspectInput in) {
        if (in == null) {
            return 0.0D;
        }
        final double lin = sanitizeNonNegative(in.linearSpeed());
        final double ang = sanitizeNonNegative(in.angularSpeed());
        final int cols = Math.max(0, in.collisionCount());
        final double impSum = sanitizeNonNegative(in.impulseSum());
        final int forces = Math.max(0, in.activeForceGroups());
        final boolean overlap = in.overlappingOtherSubLevel();

        if (lin < 0.01D && ang < 0.01D && cols == 0 && !overlap && forces == 0) {
            return 0.0D;
        }

        double score = 0.0D;
        score += Math.min(cols, 50) * 10.0D;
        score += Math.min(impSum, 500.0D) * 0.2D;
        if (overlap) {
            score += 50.0D;
        }
        score += Math.min(ang, 50.0D) * 4.0D;
        score += Math.min(lin, 50.0D) * 1.5D;
        score += Math.min(forces, 16) * 3.0D;
        score += Math.log10(Math.max(10L, in.boundsVolume())) * 2.0D;
        return score;
    }

    private static double sanitizeNonNegative(final double value) {
        return Double.isFinite(value) && value > 0.0D ? value : 0.0D;
    }

    /**
     * Identifies a parked, zero-force sub-level continuously grinding against terrain or another
     * rigid body (e.g., {@code v < 0.05, w < 0.05, forceGroups == 0, col >= minCollisions}), which
     * causes isolated 40-80 ms Rapier substep spikes while keeping dimension-wide EMA below alertMs.
     */
    public static boolean isStationaryJamSample(
            final double linearSpeed,
            final double angularSpeed,
            final int activeForceGroups,
            final int collisionCount,
            final int minCollisions,
            final boolean alreadyFrozen
    ) {
        if (alreadyFrozen || activeForceGroups > 0) {
            return false;
        }
        final int threshold = Math.max(4, minCollisions);
        if (collisionCount < threshold) {
            return false;
        }
        final double lin = sanitizeNonNegative(linearSpeed);
        final double ang = sanitizeNonNegative(angularSpeed);
        return lin < STATIONARY_JAM_MAX_LINEAR_SPEED && ang < STATIONARY_JAM_MAX_ANGULAR_SPEED;
    }

    /**
     * Identifies an unmanned, powered sub-level (active force groups left on with no nearby players)
     * that is physically wedged against terrain or another body ({@code v < 0.05, w < 0.05,
     * forceGroups > 0, col >= minCollisions, !hasNearbyPlayer}), burning Rapier solver CPU while
     * nobody is aboard or nearby.
     */
    public static boolean isUnmannedPoweredJamSample(
            final double linearSpeed,
            final double angularSpeed,
            final int activeForceGroups,
            final int collisionCount,
            final int minCollisions,
            final boolean hasNearbyPlayer,
            final boolean alreadyFrozen
    ) {
        if (alreadyFrozen || hasNearbyPlayer || activeForceGroups <= 0) {
            return false;
        }
        final int threshold = Math.max(4, minCollisions);
        if (collisionCount < threshold) {
            return false;
        }
        final double lin = sanitizeNonNegative(linearSpeed);
        final double ang = sanitizeNonNegative(angularSpeed);
        return lin < STATIONARY_JAM_MAX_LINEAR_SPEED && ang < STATIONARY_JAM_MAX_ANGULAR_SPEED;
    }

    /**
     * Tracks per-sublevel consecutive stationary-jam ticks cleanly without Minecraft dependencies.
     */
    public static final class StationaryJamTracker {
        private final Map<UUID, Integer> streaks = new HashMap<>();

        public boolean hasAnyActiveStreak() {
            return !this.streaks.isEmpty();
        }

        public int streakOf(final UUID id) {
            if (id == null) {
                return 0;
            }
            return this.streaks.getOrDefault(id, 0);
        }

        /**
         * Updates the consecutive stationary-jam streak for {@code id}. Returns {@code true} on the
         * tick the streak reaches {@code sustainTicks} (and resets the streak to 0 to prepare for
         * post-unfreeze probing).
         */
        public boolean recordSample(final UUID id, final boolean isStationaryJam, final int sustainTicks) {
            if (id == null) {
                return false;
            }
            if (!isStationaryJam) {
                this.streaks.remove(id);
                return false;
            }
            final int required = Math.max(1, sustainTicks);
            final int next = this.streaks.getOrDefault(id, 0) + 1;
            if (next >= required) {
                this.streaks.remove(id);
                return true;
            }
            this.streaks.put(id, next);
            return false;
        }

        public void clear(final UUID id) {
            if (id != null) {
                this.streaks.remove(id);
            }
        }

        public void retainOnly(final Set<UUID> liveIds) {
            if (this.streaks.isEmpty()) {
                return;
            }
            if (liveIds == null || liveIds.isEmpty()) {
                this.streaks.clear();
                return;
            }
            this.streaks.keySet().retainAll(liveIds);
        }

        public void reset() {
            this.streaks.clear();
        }
    }

    public static final class DimensionTracker {
        private Tier tier = Tier.NORMAL;
        private double emaMs = 0.0D;
        private double normalizedEmaMs = 0.0D;
        private double lastStepMs = 0.0D;
        private double peakStepMs = 0.0D;
        private int overBudgetStreak = 0;
        private int recoveryStreak = 0;
        private int ticksInCurrentTier = 0;
        private long tickCounter = 0L;
        private long totalStepsMeasured = 0L;
        private long totalStepsSkipped = 0L;
        private long totalSubstepCaps = 0L;
        private long lastAlertTick = Long.MIN_VALUE / 4L;
        private Tier lastAlertTier = Tier.NORMAL;
        private long lastOpAlertTick = Long.MIN_VALUE / 4L;
        private Tier lastOpAlertTier = Tier.NORMAL;
        private long lastFreezeTick = Long.MIN_VALUE / 4L;

        public Tier tier() {
            return this.tier;
        }

        public double emaMs() {
            return this.emaMs;
        }

        public double normalizedEmaMs() {
            return this.normalizedEmaMs;
        }

        public int ticksInCurrentTier() {
            return this.ticksInCurrentTier;
        }

        public double lastStepMs() {
            return this.lastStepMs;
        }

        public double peakStepMs() {
            return this.peakStepMs;
        }

        public long totalStepsMeasured() {
            return this.totalStepsMeasured;
        }

        public long totalStepsSkipped() {
            return this.totalStepsSkipped;
        }

        public long totalSubstepCaps() {
            return this.totalSubstepCaps;
        }

        public void recordSubstepCap() {
            this.totalSubstepCaps++;
        }

        public boolean shouldSkipThisTick(final int maxDivisor) {
            this.tickCounter++;
            final int divisor = this.tier.effectiveDivisor(maxDivisor);
            if (divisor <= 1) {
                return false;
            }
            if ((this.tickCounter % divisor) != 0L) {
                this.totalStepsSkipped++;
                return true;
            }
            return false;
        }

        public int effectiveSubsteps(final int configuredSubsteps) {
            if (configuredSubsteps <= 1) {
                return Math.max(1, configuredSubsteps);
            }
            return this.tier == Tier.NORMAL ? configuredSubsteps : 1;
        }

        public boolean canEmitAlert(final long gameTime, final long minCooldownTicks) {
            if (gameTime - this.lastAlertTick >= minCooldownTicks) {
                this.lastAlertTick = gameTime;
                return true;
            }
            return false;
        }

        public void markAlertEmitted(final long gameTime) {
            this.lastAlertTick = gameTime;
        }

        /**
         * Rate-limits watchdog log/nearby-player alerts while still letting genuine upward tier
         * escalations (strictly higher tier than the last alerted tier) pass immediately.
         * Repeated re-entry into the same tier (e.g. NORMAL -> SUBSTEP_REDUCED) must honor
         * {@code minCooldownTicks}.
         */
        public boolean shouldEmitWatchdogAlert(
                final long gameTime,
                final Tier currentTier,
                final boolean escalated,
                final long minCooldownTicks
        ) {
            final Tier effTier = currentTier != null ? currentTier : Tier.NORMAL;
            final boolean cooldownExpired = (gameTime - this.lastAlertTick) >= minCooldownTicks;
            final boolean strictlyHigherTier = escalated && effTier.level() > this.lastAlertTier.level();
            if (cooldownExpired || strictlyHigherTier) {
                this.lastAlertTick = gameTime;
                this.lastAlertTier = effTier;
                return true;
            }
            return false;
        }

        /**
         * Rate-limits OP chat alerts: repeated Tier-1 escalations honor {@code opCooldownTicks},
         * while escalations to a strictly higher protection tier (e.g. PROTECT_HALF / PROTECT_QUARTER)
         * notify OPs immediately.
         */
        public boolean shouldNotifyOps(
                final long gameTime,
                final Tier currentTier,
                final boolean escalated,
                final long opCooldownTicks
        ) {
            if (!escalated) {
                return false;
            }
            final Tier effTier = currentTier != null ? currentTier : Tier.NORMAL;
            final boolean cooldownExpired = (gameTime - this.lastOpAlertTick) >= opCooldownTicks;
            final boolean strictlyHigherTier = effTier.level() > this.lastOpAlertTier.level();
            if (cooldownExpired || strictlyHigherTier) {
                this.lastOpAlertTick = gameTime;
                this.lastOpAlertTier = effTier;
                return true;
            }
            return false;
        }

        public boolean canTriggerAutoFreeze(final long gameTime, final long minCooldownTicks) {
            if (gameTime - this.lastFreezeTick >= minCooldownTicks) {
                this.lastFreezeTick = gameTime;
                return true;
            }
            return false;
        }

        public void markAutoFreezeTriggered(final long gameTime) {
            this.lastFreezeTick = gameTime;
        }

        /**
         * Updates rolling EMA and evaluates tier transitions using hysteresis.
         * Backwards-compatible overload assuming no substep scaling ({@code 1/1}).
         */
        public StepDecision recordMeasuredStep(
                final double rawElapsedMs,
                final double alertMs,
                final double protectMs,
                final int sustainTicks,
                final int maxDivisor
        ) {
            return recordMeasuredStep(rawElapsedMs, 1, 1, alertMs, protectMs, sustainTicks, maxDivisor);
        }

        /**
         * Updates rolling wall-clock EMA and substep-normalized EMA, then evaluates tier transitions
         * using hysteresis and minimum tier dwell time.
         *
         * <p>When {@link Tier#SUBSTEP_REDUCED} drops substeps from e.g. 2 to 1, raw step duration
         * roughly halves even though the underlying physics scene has not become lighter. Comparing
         * {@code SUBSTEP_REDUCED -> NORMAL} recovery against {@code max(emaMs, normalizedEmaMs)}
         * eliminates self-induced ping-pong oscillation while keeping escalation decisions based on
         * truthful wall-clock {@code emaMs}.
         *
         * <p>Note: only called on ticks where physics actually executed (never on skipped pacing ticks),
         * so skipped ticks never artificially drag EMA toward zero and cause oscillation.
         */
        public StepDecision recordMeasuredStep(
                final double rawElapsedMs,
                final int configuredSubsteps,
                final int appliedSubsteps,
                final double alertMs,
                final double protectMs,
                final int sustainTicks,
                final int maxDivisor
        ) {
            final double elapsedMs = sanitizeNonNegative(rawElapsedMs);
            final int effConfigured = Math.max(1, configuredSubsteps);
            final int effApplied = Math.max(1, appliedSubsteps);
            final double substepScale = effApplied < effConfigured
                    ? ((double) effConfigured / (double) effApplied)
                    : 1.0D;
            final double normalizedSampleMs = elapsedMs * substepScale;

            final double effAlertMs = Math.max(1.0D, alertMs);
            final double effProtectMs = Math.max(effAlertMs, protectMs);
            final int effSustain = Math.max(5, sustainTicks);
            final int severeSustain = Math.max(5, effSustain / 2);
            final int recoveryRequired = Math.max(10, effSustain / 2);
            final int normalRecoveryRequired = Math.max(10, effSustain);
            final int minNormalDwell = Math.max(15, effSustain);

            this.totalStepsMeasured++;
            this.ticksInCurrentTier++;
            this.lastStepMs = elapsedMs;
            if (elapsedMs > this.peakStepMs) {
                this.peakStepMs = elapsedMs;
            }
            if (this.totalStepsMeasured == 1L) {
                this.emaMs = elapsedMs;
                this.normalizedEmaMs = normalizedSampleMs;
            } else {
                this.emaMs = EMA_ALPHA * elapsedMs + (1.0D - EMA_ALPHA) * this.emaMs;
                this.normalizedEmaMs = EMA_ALPHA * normalizedSampleMs + (1.0D - EMA_ALPHA) * this.normalizedEmaMs;
            }

            final Tier prev = this.tier;
            boolean escalated = false;
            boolean recovered = false;

            if (this.tier == Tier.NORMAL) {
                if (this.emaMs >= effAlertMs) {
                    this.overBudgetStreak++;
                    this.recoveryStreak = 0;
                    final int needed = this.emaMs >= effProtectMs * 2.0D ? severeSustain : effSustain;
                    if (this.overBudgetStreak >= needed) {
                        this.tier = Tier.SUBSTEP_REDUCED;
                        this.overBudgetStreak = 0;
                        escalated = true;
                    }
                } else {
                    this.overBudgetStreak = 0;
                }
            } else if (this.tier == Tier.SUBSTEP_REDUCED) {
                final double recoveryLoadMs = Math.max(this.emaMs, this.normalizedEmaMs);
                if (this.emaMs >= effProtectMs) {
                    this.overBudgetStreak++;
                    this.recoveryStreak = 0;
                    final int needed = this.emaMs >= effProtectMs * 1.75D ? severeSustain : effSustain;
                    if (this.overBudgetStreak >= needed) {
                        this.tier = Tier.PROTECT_HALF;
                        this.overBudgetStreak = 0;
                        escalated = true;
                    }
                } else if (recoveryLoadMs < effAlertMs * RECOVERY_RATIO) {
                    this.overBudgetStreak = 0;
                    this.recoveryStreak++;
                    if (this.recoveryStreak >= normalRecoveryRequired && this.ticksInCurrentTier >= minNormalDwell) {
                        this.tier = Tier.NORMAL;
                        this.recoveryStreak = 0;
                        recovered = true;
                    }
                } else {
                    this.overBudgetStreak = 0;
                    this.recoveryStreak = 0;
                }
            } else if (this.tier == Tier.PROTECT_HALF) {
                if (maxDivisor > 2 && this.emaMs >= effProtectMs * SEVERE_PROTECT_MULTIPLIER) {
                    this.overBudgetStreak++;
                    this.recoveryStreak = 0;
                    if (this.overBudgetStreak >= severeSustain) {
                        this.tier = Tier.PROTECT_QUARTER;
                        this.overBudgetStreak = 0;
                        escalated = true;
                    }
                } else if (this.emaMs < effAlertMs * RECOVERY_RATIO) {
                    this.overBudgetStreak = 0;
                    this.recoveryStreak++;
                    if (this.recoveryStreak >= recoveryRequired) {
                        this.tier = Tier.SUBSTEP_REDUCED;
                        this.recoveryStreak = 0;
                        recovered = true;
                    }
                } else {
                    this.overBudgetStreak = 0;
                    this.recoveryStreak = 0;
                }
            } else { // PROTECT_QUARTER
                if (this.emaMs < effProtectMs * 0.85D) {
                    this.recoveryStreak++;
                    if (this.recoveryStreak >= recoveryRequired) {
                        this.tier = Tier.PROTECT_HALF;
                        this.recoveryStreak = 0;
                        recovered = true;
                    }
                } else {
                    this.recoveryStreak = 0;
                }
            }

            if (escalated || recovered) {
                this.ticksInCurrentTier = 0;
            }

            final boolean shouldAlert = escalated || (this.tier != Tier.NORMAL && this.emaMs >= effAlertMs);
            final boolean shouldAutoFreeze = (escalated && this.tier.level() >= Tier.PROTECT_HALF.level())
                    || (this.tier.level() >= Tier.PROTECT_HALF.level() && this.emaMs >= effProtectMs);

            return new StepDecision(prev, this.tier, this.emaMs, escalated, recovered, shouldAlert, shouldAutoFreeze);
        }

        public void reset() {
            this.tier = Tier.NORMAL;
            this.emaMs = 0.0D;
            this.normalizedEmaMs = 0.0D;
            this.lastStepMs = 0.0D;
            this.peakStepMs = 0.0D;
            this.overBudgetStreak = 0;
            this.recoveryStreak = 0;
            this.ticksInCurrentTier = 0;
            this.tickCounter = 0L;
            this.totalStepsMeasured = 0L;
            this.totalStepsSkipped = 0L;
            this.totalSubstepCaps = 0L;
            this.lastAlertTick = Long.MIN_VALUE / 4L;
            this.lastAlertTier = Tier.NORMAL;
            this.lastOpAlertTick = Long.MIN_VALUE / 4L;
            this.lastOpAlertTier = Tier.NORMAL;
            this.lastFreezeTick = Long.MIN_VALUE / 4L;
        }
    }
}
