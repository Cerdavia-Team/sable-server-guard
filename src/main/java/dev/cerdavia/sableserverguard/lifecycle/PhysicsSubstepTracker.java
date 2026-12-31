package dev.cerdavia.sableserverguard.lifecycle;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks a monotonic per-invocation physics tick sequence across {@code SubLevelPhysicsSystem#tickPipelinePhysics}.
 *
 * <p>Used by optional third-party actor guards (such as {@code Aeroworks}'s {@code GyroscopeController})
 * that deduplicate multiple block entities per physics substep using {@code getPartialPhysicsTick()}.
 * When {@code substepsPerTick == 1} (for example during {@code SUBSTEP_REDUCED} or user configuration)
 * or when a single substep cap skips remaining substeps, {@code getPartialPhysicsTick()} repeats the
 * exact same double value ({@code 1.0} or {@code 0.5}) on consecutive ticks; checking this monotonic
 * sequence ensures per-substep deduplication never stalls across tick boundaries.
 */
public final class PhysicsSubstepTracker {
    private static final AtomicLong PHYSICS_TICK_SEQ = new AtomicLong(0L);

    private PhysicsSubstepTracker() {
    }

    public static long beginPhysicsTick() {
        return PHYSICS_TICK_SEQ.incrementAndGet();
    }

    public static long currentPhysicsTickSeq() {
        return PHYSICS_TICK_SEQ.get();
    }

    public static void resetForTests() {
        PHYSICS_TICK_SEQ.set(0L);
    }
}
