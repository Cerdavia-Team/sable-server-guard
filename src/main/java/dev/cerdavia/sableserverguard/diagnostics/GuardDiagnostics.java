package dev.cerdavia.sableserverguard.diagnostics;

import dev.cerdavia.sableserverguard.config.SableGuardConfig;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;

public final class GuardDiagnostics {
    private static final Logger LOGGER = LoggerFactory.getLogger("SableServerGuard");

    private static final Object WARN_LOCK = new Object();
    private static volatile int maxTrackedKeys = SableGuardConfig.defaults().maxTrackedWarningKeys();
    private static volatile int warnCadence = SableGuardConfig.defaults().warnEveryNOccurrences();
    private static volatile boolean trackBypassCounters = SableGuardConfig.defaults().trackBypassCounters();

    private static final LinkedHashMap<String, Integer> WARN_COUNTS = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, Integer> eldest) {
            return this.size() > maxTrackedKeys;
        }
    };

    // Lifecycle anomaly counters (cold paths, always tracked)
    private static final LongAdder STALE_BLOCK_ENTITY_STOPS = new LongAdder();
    private static final LongAdder IDEMPOTENT_REMOVAL_SKIPS = new LongAdder();
    private static final LongAdder STALE_REMOVAL_REFUSALS = new LongAdder();
    private static final LongAdder ORPHAN_INDEX_CLEANUPS = new LongAdder();
    private static final LongAdder HEATMAP_SPLIT_STOPS = new LongAdder();
    private static final LongAdder INCOMPLETE_REMOVAL_QUARANTINES = new LongAdder();
    private static final LongAdder REMOVED_BODY_GUARD_TRIPS = new LongAdder();
    private static final LongAdder DRAGON_MIST_RECURSION_BLOCKS = new LongAdder();
    private static final LongAdder AREA_EFFECT_CLOUD_CAP_DROPS = new LongAdder();
    private static final LongAdder VOID_SUB_LEVEL_FREEZES = new LongAdder();
    private static final LongAdder HOLDING_THRASH_BACKOFFS = new LongAdder();
    private static final LongAdder HOLDING_THRASH_SKIPS = new LongAdder();
    private static final LongAdder ALTITUDE_CEILING_CLAMPS = new LongAdder();
    private static final LongAdder ASSEMBLED_BOUNDS_SYNCS = new LongAdder();
    private static final LongAdder ZERO_BOUNDS_REPAIRS = new LongAdder();
    private static final LongAdder BOGUS_UNLOAD_BLOCKS = new LongAdder();
    private static final LongAdder DSYNC_STRIPPED = new LongAdder();
    private static final LongAdder ZOMBIE_PLUNGERS_PRUNED = new LongAdder();
    private static final LongAdder PHYSICS_WATCHDOG_ALERTS = new LongAdder();
    private static final LongAdder PHYSICS_SUBSTEP_DROPS = new LongAdder();
    private static final LongAdder PHYSICS_STEP_SKIPS = new LongAdder();
    private static final LongAdder PHYSICS_SOFT_FREEZES = new LongAdder();
    private static final LongAdder PHYSICS_SUBSTEP_CAPS = new LongAdder();
    private static final LongAdder PHYSICS_STATIONARY_JAM_FREEZES = new LongAdder();
    private static final LongAdder PHYSICS_UNMANNED_POWERED_JAM_FREEZES = new LongAdder();
    private static final LongAdder PHYSICS_UNMANNED_POWERED_JAM_WAKES = new LongAdder();
    private static final LongAdder GYROSCOPE_STALLS_PREVENTED = new LongAdder();
    private static final LongAdder REENTRANT_PHYSICS_OPS_DEFERRED = new LongAdder();

    // Collision guard circuit-breaker counters (cold anomaly paths, always tracked)
    private static final LongAdder COLLISION_NON_FINITE_TRIPS = new LongAdder();
    private static final LongAdder COLLISION_SPEED_LIMIT_TRIPS = new LongAdder();
    private static final LongAdder COLLISION_VOLUME_CAP_TRIPS = new LongAdder();

    // Hot-path bypass / prune counters (gated by trackBypassCounters)
    private static final LongAdder ENTITY_COLLISION_BYPASSES = new LongAdder();
    private static final LongAdder SUB_LEVEL_BLOCK_COLLISION_BYPASSES = new LongAdder();
    private static final LongAdder COLLISION_PLOT_PRUNES = new LongAdder();
    private static final LongAdder COLLISION_TNT_BYPASSES = new LongAdder();
    private static final LongAdder CHUNK_READ_GUARD_HITS = new LongAdder();
    private static final LongAdder BLOCK_CHANGE_FAST_SKIPS = new LongAdder();

    private GuardDiagnostics() {
    }

    public static void configure(final SableGuardConfig config) {
        maxTrackedKeys = config.maxTrackedWarningKeys();
        warnCadence = config.warnEveryNOccurrences();
        trackBypassCounters = config.trackBypassCounters();
        synchronized (WARN_LOCK) {
            while (WARN_COUNTS.size() > maxTrackedKeys) {
                final var it = WARN_COUNTS.entrySet().iterator();
                if (!it.hasNext()) {
                    break;
                }
                it.next();
                it.remove();
            }
        }
    }

    /**
     * Increments the bounded warning counter for {@code key} and returns the new count if a log line
     * should be emitted (1st occurrence and every {@code warnCadence} occurrences), or {@code 0} if suppressed.
     */
    public static int nextEmittedCount(final String key) {
        final int count;
        synchronized (WARN_LOCK) {
            count = WARN_COUNTS.getOrDefault(key, 0) + 1;
            WARN_COUNTS.put(key, count);
        }
        final int cadence = warnCadence;
        return (count == 1 || (cadence > 0 && count % cadence == 0)) ? count : 0;
    }

    public static void warnLimited(final String key, final String message, final Object... args) {
        final int emitted = nextEmittedCount(key);
        if (emitted <= 0) {
            return;
        }
        final Object[] withCount = new Object[args.length + 1];
        System.arraycopy(args, 0, withCount, 0, args.length);
        withCount[args.length] = emitted;
        LOGGER.warn(message + " [occurrences={}]", withCount);
    }

    public static void error(final String message, final Throwable throwable, final Object... args) {
        final String rendered = MessageFormatter.arrayFormat(message, args).getMessage();
        LOGGER.error(rendered, throwable);
    }

    public static void recordStaleBlockEntityStop() {
        STALE_BLOCK_ENTITY_STOPS.increment();
    }

    public static void recordIdempotentRemovalSkip() {
        IDEMPOTENT_REMOVAL_SKIPS.increment();
    }

    public static void recordStaleRemovalRefusal() {
        STALE_REMOVAL_REFUSALS.increment();
    }

    public static void recordOrphanIndexCleanup() {
        ORPHAN_INDEX_CLEANUPS.increment();
    }

    public static void recordHeatmapSplitStop() {
        HEATMAP_SPLIT_STOPS.increment();
    }

    public static void recordIncompleteRemovalQuarantine() {
        INCOMPLETE_REMOVAL_QUARANTINES.increment();
    }

    public static void recordRemovedBodyGuardTrip() {
        REMOVED_BODY_GUARD_TRIPS.increment();
    }

    public static void recordDragonMistRecursionBlock() {
        DRAGON_MIST_RECURSION_BLOCKS.increment();
    }

    public static void recordAreaEffectCloudCapDrop() {
        AREA_EFFECT_CLOUD_CAP_DROPS.increment();
    }

    public static void recordVoidSubLevelFreeze() {
        VOID_SUB_LEVEL_FREEZES.increment();
    }

    public static void recordHoldingThrashBackoff() {
        HOLDING_THRASH_BACKOFFS.increment();
    }

    public static void recordHoldingThrashSkip() {
        HOLDING_THRASH_SKIPS.increment();
    }

    public static void recordAltitudeCeilingClamp() {
        ALTITUDE_CEILING_CLAMPS.increment();
    }

    public static void recordAssembledBoundsSync() {
        ASSEMBLED_BOUNDS_SYNCS.increment();
    }

    public static void recordZeroBoundsRepair() {
        ZERO_BOUNDS_REPAIRS.increment();
    }

    public static void recordBogusUnloadBlock() {
        BOGUS_UNLOAD_BLOCKS.increment();
    }

    public static void recordDsyncStripped() {
        DSYNC_STRIPPED.increment();
    }

    public static void recordZombiePlungersPruned(final long count) {
        if (count > 0L) {
            ZOMBIE_PLUNGERS_PRUNED.add(count);
        }
    }

    public static void recordPhysicsWatchdogAlert() {
        PHYSICS_WATCHDOG_ALERTS.increment();
    }

    public static void recordPhysicsSubstepDrop() {
        PHYSICS_SUBSTEP_DROPS.increment();
    }

    public static void recordPhysicsStepSkip() {
        PHYSICS_STEP_SKIPS.increment();
    }

    public static void recordPhysicsSoftFreeze() {
        PHYSICS_SOFT_FREEZES.increment();
    }

    public static void recordPhysicsSubstepCap() {
        PHYSICS_SUBSTEP_CAPS.increment();
    }

    public static void recordPhysicsStationaryJamFreeze() {
        PHYSICS_STATIONARY_JAM_FREEZES.increment();
    }

    public static void recordPhysicsUnmannedPoweredJamFreeze() {
        PHYSICS_UNMANNED_POWERED_JAM_FREEZES.increment();
    }

    public static void recordPhysicsUnmannedPoweredJamWake() {
        PHYSICS_UNMANNED_POWERED_JAM_WAKES.increment();
    }

    public static void recordGyroscopeStallPrevented() {
        GYROSCOPE_STALLS_PREVENTED.increment();
    }

    public static void recordReentrantPhysicsOpDeferred() {
        REENTRANT_PHYSICS_OPS_DEFERRED.increment();
    }

    public static void recordCollisionNonFiniteTrip() {
        COLLISION_NON_FINITE_TRIPS.increment();
    }

    public static void recordCollisionSpeedLimitTrip() {
        COLLISION_SPEED_LIMIT_TRIPS.increment();
    }

    public static void recordCollisionVolumeCapTrip() {
        COLLISION_VOLUME_CAP_TRIPS.increment();
    }

    public static void recordEntityCollisionBypass() {
        if (trackBypassCounters) {
            ENTITY_COLLISION_BYPASSES.increment();
        }
    }

    public static void recordSubLevelBlockCollisionBypass() {
        if (trackBypassCounters) {
            SUB_LEVEL_BLOCK_COLLISION_BYPASSES.increment();
        }
    }

    public static void recordCollisionPlotPrune() {
        if (trackBypassCounters) {
            COLLISION_PLOT_PRUNES.increment();
        }
    }

    public static void recordCollisionTntBypass() {
        if (trackBypassCounters) {
            COLLISION_TNT_BYPASSES.increment();
        }
    }

    public static void recordChunkReadGuardHit() {
        if (trackBypassCounters) {
            CHUNK_READ_GUARD_HITS.increment();
        }
    }

    public static void recordBlockChangeFastSkip() {
        if (trackBypassCounters) {
            BLOCK_CHANGE_FAST_SKIPS.increment();
        }
    }

    public static Snapshot snapshot() {
        final int trackedKeys;
        synchronized (WARN_LOCK) {
            trackedKeys = WARN_COUNTS.size();
        }
        return new Snapshot(
                trackedKeys,
                maxTrackedKeys,
                STALE_BLOCK_ENTITY_STOPS.sum(),
                IDEMPOTENT_REMOVAL_SKIPS.sum(),
                STALE_REMOVAL_REFUSALS.sum(),
                ORPHAN_INDEX_CLEANUPS.sum(),
                HEATMAP_SPLIT_STOPS.sum(),
                INCOMPLETE_REMOVAL_QUARANTINES.sum(),
                REMOVED_BODY_GUARD_TRIPS.sum(),
                DRAGON_MIST_RECURSION_BLOCKS.sum(),
                AREA_EFFECT_CLOUD_CAP_DROPS.sum(),
                VOID_SUB_LEVEL_FREEZES.sum(),
                HOLDING_THRASH_BACKOFFS.sum(),
                HOLDING_THRASH_SKIPS.sum(),
                ALTITUDE_CEILING_CLAMPS.sum(),
                ASSEMBLED_BOUNDS_SYNCS.sum(),
                ZERO_BOUNDS_REPAIRS.sum(),
                BOGUS_UNLOAD_BLOCKS.sum(),
                DSYNC_STRIPPED.sum(),
                ZOMBIE_PLUNGERS_PRUNED.sum(),
                PHYSICS_WATCHDOG_ALERTS.sum(),
                PHYSICS_SUBSTEP_DROPS.sum(),
                PHYSICS_STEP_SKIPS.sum(),
                PHYSICS_SOFT_FREEZES.sum(),
                PHYSICS_SUBSTEP_CAPS.sum(),
                PHYSICS_STATIONARY_JAM_FREEZES.sum(),
                PHYSICS_UNMANNED_POWERED_JAM_FREEZES.sum(),
                PHYSICS_UNMANNED_POWERED_JAM_WAKES.sum(),
                GYROSCOPE_STALLS_PREVENTED.sum(),
                REENTRANT_PHYSICS_OPS_DEFERRED.sum(),
                COLLISION_NON_FINITE_TRIPS.sum(),
                COLLISION_SPEED_LIMIT_TRIPS.sum(),
                COLLISION_VOLUME_CAP_TRIPS.sum(),
                ENTITY_COLLISION_BYPASSES.sum(),
                SUB_LEVEL_BLOCK_COLLISION_BYPASSES.sum(),
                COLLISION_PLOT_PRUNES.sum(),
                COLLISION_TNT_BYPASSES.sum(),
                CHUNK_READ_GUARD_HITS.sum(),
                BLOCK_CHANGE_FAST_SKIPS.sum()
        );
    }

    public static void reset() {
        AviationCounters.resetAll();
        synchronized (WARN_LOCK) {
            WARN_COUNTS.clear();
        }
        STALE_BLOCK_ENTITY_STOPS.reset();
        IDEMPOTENT_REMOVAL_SKIPS.reset();
        STALE_REMOVAL_REFUSALS.reset();
        ORPHAN_INDEX_CLEANUPS.reset();
        HEATMAP_SPLIT_STOPS.reset();
        INCOMPLETE_REMOVAL_QUARANTINES.reset();
        REMOVED_BODY_GUARD_TRIPS.reset();
        DRAGON_MIST_RECURSION_BLOCKS.reset();
        AREA_EFFECT_CLOUD_CAP_DROPS.reset();
        VOID_SUB_LEVEL_FREEZES.reset();
        HOLDING_THRASH_BACKOFFS.reset();
        HOLDING_THRASH_SKIPS.reset();
        ALTITUDE_CEILING_CLAMPS.reset();
        ASSEMBLED_BOUNDS_SYNCS.reset();
        ZERO_BOUNDS_REPAIRS.reset();
        BOGUS_UNLOAD_BLOCKS.reset();
        DSYNC_STRIPPED.reset();
        ZOMBIE_PLUNGERS_PRUNED.reset();
        PHYSICS_WATCHDOG_ALERTS.reset();
        PHYSICS_SUBSTEP_DROPS.reset();
        PHYSICS_STEP_SKIPS.reset();
        PHYSICS_SOFT_FREEZES.reset();
        PHYSICS_SUBSTEP_CAPS.reset();
        PHYSICS_STATIONARY_JAM_FREEZES.reset();
        PHYSICS_UNMANNED_POWERED_JAM_FREEZES.reset();
        PHYSICS_UNMANNED_POWERED_JAM_WAKES.reset();
        GYROSCOPE_STALLS_PREVENTED.reset();
        REENTRANT_PHYSICS_OPS_DEFERRED.reset();
        COLLISION_NON_FINITE_TRIPS.reset();
        COLLISION_SPEED_LIMIT_TRIPS.reset();
        COLLISION_VOLUME_CAP_TRIPS.reset();
        ENTITY_COLLISION_BYPASSES.reset();
        SUB_LEVEL_BLOCK_COLLISION_BYPASSES.reset();
        COLLISION_PLOT_PRUNES.reset();
        COLLISION_TNT_BYPASSES.reset();
        CHUNK_READ_GUARD_HITS.reset();
        BLOCK_CHANGE_FAST_SKIPS.reset();
    }

    public record Snapshot(
            int trackedWarningKeys,
            int maxTrackedWarningKeys,
            long staleBlockEntityStops,
            long idempotentRemovalSkips,
            long staleRemovalRefusals,
            long orphanIndexCleanups,
            long heatmapSplitStops,
            long incompleteRemovalQuarantines,
            long removedBodyGuardTrips,
            long dragonMistRecursionBlocks,
            long areaEffectCloudCapDrops,
            long voidSubLevelFreezes,
            long holdingThrashBackoffs,
            long holdingThrashSkips,
            long altitudeCeilingClamps,
            long assembledBoundsSyncs,
            long zeroBoundsRepairs,
            long bogusUnloadBlocks,
            long dsyncStripped,
            long zombiePlungersPruned,
            long physicsWatchdogAlerts,
            long physicsSubstepDrops,
            long physicsStepSkips,
            long physicsSoftFreezes,
            long physicsSubstepCaps,
            long physicsStationaryJamFreezes,
            long physicsUnmannedPoweredJamFreezes,
            long physicsUnmannedPoweredJamWakes,
            long gyroscopeStallsPrevented,
            long reentrantPhysicsOpsDeferred,
            long collisionNonFiniteTrips,
            long collisionSpeedLimitTrips,
            long collisionVolumeCapTrips,
            long entityCollisionBypasses,
            long subLevelBlockCollisionBypasses,
            long collisionPlotPrunes,
            long collisionTntBypasses,
            long chunkReadGuardHits,
            long blockChangeFastSkips
    ) {
    }
}
