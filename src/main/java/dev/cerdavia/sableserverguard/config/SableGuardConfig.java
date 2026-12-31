package dev.cerdavia.sableserverguard.config;

public record SableGuardConfig(
        boolean lifecycleEnabled,
        boolean yieldToSableBetterTps,
        boolean freezeVoidSubLevels,
        double voidFreezeDepthBelowMinY,
        boolean holdingThrashBackoffEnabled,
        boolean softAltitudeCeilingEnabled,
        double softAltitudeCeilingY,
        boolean zeroBoundsGuardEnabled,
        boolean stripHardcodedDsync,
        boolean physicsWatchdogEnabled,
        double physicsAlertMs,
        double physicsProtectMs,
        int physicsSustainTicks,
        double physicsSingleSubstepCapMs,
        boolean physicsAutoFreezeSuspects,
        int physicsSoftFreezeTicks,
        int physicsMaxStepDivisor,
        boolean physicsStationaryJamGuardEnabled,
        int physicsStationaryJamMinCollisions,
        int physicsStationaryJamSustainTicks,
        int physicsStationaryJamSoftFreezeTicks,
        boolean physicsUnmannedPoweredJamGuardEnabled,
        int physicsUnmannedPoweredJamMinCollisions,
        int physicsUnmannedPoweredJamSustainTicks,
        int physicsUnmannedPoweredJamSoftFreezeTicks,
        double physicsUnmannedPoweredJamPlayerRadius,
        boolean chunkLeakGuardEnabled,
        boolean aviationGuardsEnabled,
        boolean itemIsolationEnabled,
        boolean skipEntityCollisions,
        boolean skipSubLevelBlockCollision,
        boolean collisionGuardEnabled,
        boolean guardNonFiniteMotion,
        double maxMotionSpeed,
        boolean pruneToPlotBounds,
        int maxLocalBlockScanVolume,
        boolean skipPrimedTntSubLevelCollision,
        boolean artOfForgingDragonMistGuard,
        boolean areaEffectCloudChunkCapEnabled,
        int maxAreaEffectCloudsPerChunk,
        int maxTrackedWarningKeys,
        int warnEveryNOccurrences,
        boolean trackBypassCounters
) {
    public static final double MIN_VOID_FREEZE_DEPTH = 0.0D;
    public static final double MAX_VOID_FREEZE_DEPTH = 4_096.0D;
    public static final double DEFAULT_VOID_FREEZE_DEPTH = 32.0D;

    public static final double MIN_SOFT_ALTITUDE_CEILING_Y = 256.0D;
    public static final double MAX_SOFT_ALTITUDE_CEILING_Y = 100_000.0D;
    public static final double DEFAULT_SOFT_ALTITUDE_CEILING_Y = 768.0D;

    public static final int MIN_WARNING_KEYS = 32;
    public static final int MAX_WARNING_KEYS = 16_384;
    public static final int MIN_WARN_CADENCE = 1;
    public static final int MAX_WARN_CADENCE = 100_000;

    public static final double MIN_MOTION_SPEED = 0.0D;
    public static final double MAX_MOTION_SPEED = 10_000.0D;
    public static final double DEFAULT_MAX_MOTION_SPEED = 128.0D;

    public static final int MIN_LOCAL_BLOCK_SCAN_VOLUME = 1_024;
    public static final int MAX_LOCAL_BLOCK_SCAN_VOLUME = 10_000_000;
    public static final int DEFAULT_MAX_LOCAL_BLOCK_SCAN_VOLUME = 65_536;

    public static final int MIN_AREA_EFFECT_CLOUDS_PER_CHUNK = 4;
    public static final int MAX_AREA_EFFECT_CLOUDS_PER_CHUNK = 1_024;
    public static final int DEFAULT_MAX_AREA_EFFECT_CLOUDS_PER_CHUNK = 32;

    public static final double MIN_PHYSICS_ALERT_MS = 1.0D;
    public static final double MAX_PHYSICS_ALERT_MS = 200.0D;
    public static final double DEFAULT_PHYSICS_ALERT_MS = 12.0D;

    public static final double MIN_PHYSICS_PROTECT_MS = 2.0D;
    public static final double MAX_PHYSICS_PROTECT_MS = 250.0D;
    public static final double DEFAULT_PHYSICS_PROTECT_MS = 18.0D;

    public static final int MIN_PHYSICS_SUSTAIN_TICKS = 5;
    public static final int MAX_PHYSICS_SUSTAIN_TICKS = 600;
    public static final int DEFAULT_PHYSICS_SUSTAIN_TICKS = 40;

    public static final double MIN_PHYSICS_SINGLE_SUBSTEP_CAP_MS = 5.0D;
    public static final double MAX_PHYSICS_SINGLE_SUBSTEP_CAP_MS = 200.0D;
    public static final double DEFAULT_PHYSICS_SINGLE_SUBSTEP_CAP_MS = 25.0D;

    public static final int MIN_PHYSICS_SOFT_FREEZE_TICKS = 20;
    public static final int MAX_PHYSICS_SOFT_FREEZE_TICKS = 6_000;
    public static final int DEFAULT_PHYSICS_SOFT_FREEZE_TICKS = 100;

    public static final int MIN_PHYSICS_MAX_STEP_DIVISOR = 1;
    public static final int MAX_PHYSICS_MAX_STEP_DIVISOR = 8;
    public static final int DEFAULT_PHYSICS_MAX_STEP_DIVISOR = 4;

    public static final int MIN_STATIONARY_JAM_COLLISIONS = 4;
    public static final int MAX_STATIONARY_JAM_COLLISIONS = 1_000;
    public static final int DEFAULT_STATIONARY_JAM_COLLISIONS = 32;

    public static final int MIN_STATIONARY_JAM_SUSTAIN_TICKS = 10;
    public static final int MAX_STATIONARY_JAM_SUSTAIN_TICKS = 1_200;
    public static final int DEFAULT_STATIONARY_JAM_SUSTAIN_TICKS = 60;

    public static final int MIN_STATIONARY_JAM_SOFT_FREEZE_TICKS = 40;
    public static final int MAX_STATIONARY_JAM_SOFT_FREEZE_TICKS = 6_000;
    public static final int DEFAULT_STATIONARY_JAM_SOFT_FREEZE_TICKS = 200;

    public static final int MIN_UNMANNED_POWERED_JAM_COLLISIONS = 4;
    public static final int MAX_UNMANNED_POWERED_JAM_COLLISIONS = 1_000;
    public static final int DEFAULT_UNMANNED_POWERED_JAM_COLLISIONS = 32;

    public static final int MIN_UNMANNED_POWERED_JAM_SUSTAIN_TICKS = 10;
    public static final int MAX_UNMANNED_POWERED_JAM_SUSTAIN_TICKS = 1_200;
    public static final int DEFAULT_UNMANNED_POWERED_JAM_SUSTAIN_TICKS = 120;

    public static final int MIN_UNMANNED_POWERED_JAM_SOFT_FREEZE_TICKS = 40;
    public static final int MAX_UNMANNED_POWERED_JAM_SOFT_FREEZE_TICKS = 6_000;
    public static final int DEFAULT_UNMANNED_POWERED_JAM_SOFT_FREEZE_TICKS = 600;

    public static final double MIN_UNMANNED_POWERED_JAM_PLAYER_RADIUS = 8.0D;
    public static final double MAX_UNMANNED_POWERED_JAM_PLAYER_RADIUS = 256.0D;
    public static final double DEFAULT_UNMANNED_POWERED_JAM_PLAYER_RADIUS = 48.0D;

    public SableGuardConfig {
        if (!Double.isFinite(voidFreezeDepthBelowMinY)) {
            voidFreezeDepthBelowMinY = DEFAULT_VOID_FREEZE_DEPTH;
        } else {
            voidFreezeDepthBelowMinY = Math.clamp(voidFreezeDepthBelowMinY, MIN_VOID_FREEZE_DEPTH, MAX_VOID_FREEZE_DEPTH);
        }
        if (!Double.isFinite(softAltitudeCeilingY)) {
            softAltitudeCeilingY = DEFAULT_SOFT_ALTITUDE_CEILING_Y;
        } else {
            softAltitudeCeilingY = Math.clamp(softAltitudeCeilingY, MIN_SOFT_ALTITUDE_CEILING_Y, MAX_SOFT_ALTITUDE_CEILING_Y);
        }
        if (!Double.isFinite(maxMotionSpeed)) {
            maxMotionSpeed = DEFAULT_MAX_MOTION_SPEED;
        } else {
            maxMotionSpeed = Math.clamp(maxMotionSpeed, MIN_MOTION_SPEED, MAX_MOTION_SPEED);
        }
        maxLocalBlockScanVolume = Math.clamp(
                maxLocalBlockScanVolume,
                MIN_LOCAL_BLOCK_SCAN_VOLUME,
                MAX_LOCAL_BLOCK_SCAN_VOLUME
        );
        maxAreaEffectCloudsPerChunk = Math.clamp(
                maxAreaEffectCloudsPerChunk,
                MIN_AREA_EFFECT_CLOUDS_PER_CHUNK,
                MAX_AREA_EFFECT_CLOUDS_PER_CHUNK
        );
        if (!Double.isFinite(physicsAlertMs)) {
            physicsAlertMs = DEFAULT_PHYSICS_ALERT_MS;
        } else {
            physicsAlertMs = Math.clamp(physicsAlertMs, MIN_PHYSICS_ALERT_MS, MAX_PHYSICS_ALERT_MS);
        }
        if (!Double.isFinite(physicsProtectMs)) {
            physicsProtectMs = Math.max(physicsAlertMs, DEFAULT_PHYSICS_PROTECT_MS);
        } else {
            physicsProtectMs = Math.clamp(physicsProtectMs, Math.max(MIN_PHYSICS_PROTECT_MS, physicsAlertMs), MAX_PHYSICS_PROTECT_MS);
        }
        physicsSustainTicks = Math.clamp(physicsSustainTicks, MIN_PHYSICS_SUSTAIN_TICKS, MAX_PHYSICS_SUSTAIN_TICKS);
        if (!Double.isFinite(physicsSingleSubstepCapMs)) {
            physicsSingleSubstepCapMs = DEFAULT_PHYSICS_SINGLE_SUBSTEP_CAP_MS;
        } else {
            physicsSingleSubstepCapMs = Math.clamp(
                    physicsSingleSubstepCapMs,
                    MIN_PHYSICS_SINGLE_SUBSTEP_CAP_MS,
                    MAX_PHYSICS_SINGLE_SUBSTEP_CAP_MS
            );
        }
        physicsSoftFreezeTicks = Math.clamp(physicsSoftFreezeTicks, MIN_PHYSICS_SOFT_FREEZE_TICKS, MAX_PHYSICS_SOFT_FREEZE_TICKS);
        physicsMaxStepDivisor = Math.clamp(physicsMaxStepDivisor, MIN_PHYSICS_MAX_STEP_DIVISOR, MAX_PHYSICS_MAX_STEP_DIVISOR);
        physicsStationaryJamMinCollisions = Math.clamp(
                physicsStationaryJamMinCollisions,
                MIN_STATIONARY_JAM_COLLISIONS,
                MAX_STATIONARY_JAM_COLLISIONS
        );
        physicsStationaryJamSustainTicks = Math.clamp(
                physicsStationaryJamSustainTicks,
                MIN_STATIONARY_JAM_SUSTAIN_TICKS,
                MAX_STATIONARY_JAM_SUSTAIN_TICKS
        );
        physicsStationaryJamSoftFreezeTicks = Math.clamp(
                physicsStationaryJamSoftFreezeTicks,
                MIN_STATIONARY_JAM_SOFT_FREEZE_TICKS,
                MAX_STATIONARY_JAM_SOFT_FREEZE_TICKS
        );
        physicsUnmannedPoweredJamMinCollisions = Math.clamp(
                physicsUnmannedPoweredJamMinCollisions,
                MIN_UNMANNED_POWERED_JAM_COLLISIONS,
                MAX_UNMANNED_POWERED_JAM_COLLISIONS
        );
        physicsUnmannedPoweredJamSustainTicks = Math.clamp(
                physicsUnmannedPoweredJamSustainTicks,
                MIN_UNMANNED_POWERED_JAM_SUSTAIN_TICKS,
                MAX_UNMANNED_POWERED_JAM_SUSTAIN_TICKS
        );
        physicsUnmannedPoweredJamSoftFreezeTicks = Math.clamp(
                physicsUnmannedPoweredJamSoftFreezeTicks,
                MIN_UNMANNED_POWERED_JAM_SOFT_FREEZE_TICKS,
                MAX_UNMANNED_POWERED_JAM_SOFT_FREEZE_TICKS
        );
        if (!Double.isFinite(physicsUnmannedPoweredJamPlayerRadius)) {
            physicsUnmannedPoweredJamPlayerRadius = DEFAULT_UNMANNED_POWERED_JAM_PLAYER_RADIUS;
        } else {
            physicsUnmannedPoweredJamPlayerRadius = Math.clamp(
                    physicsUnmannedPoweredJamPlayerRadius,
                    MIN_UNMANNED_POWERED_JAM_PLAYER_RADIUS,
                    MAX_UNMANNED_POWERED_JAM_PLAYER_RADIUS
            );
        }
        maxTrackedWarningKeys = Math.clamp(maxTrackedWarningKeys, MIN_WARNING_KEYS, MAX_WARNING_KEYS);
        warnEveryNOccurrences = Math.clamp(warnEveryNOccurrences, MIN_WARN_CADENCE, MAX_WARN_CADENCE);
    }

    /** Backwards-compatible 38-arg constructor (defaults unmanned powered jam guard to safe values). */
    public SableGuardConfig(
            final boolean lifecycleEnabled,
            final boolean yieldToSableBetterTps,
            final boolean freezeVoidSubLevels,
            final double voidFreezeDepthBelowMinY,
            final boolean holdingThrashBackoffEnabled,
            final boolean softAltitudeCeilingEnabled,
            final double softAltitudeCeilingY,
            final boolean zeroBoundsGuardEnabled,
            final boolean stripHardcodedDsync,
            final boolean physicsWatchdogEnabled,
            final double physicsAlertMs,
            final double physicsProtectMs,
            final int physicsSustainTicks,
            final double physicsSingleSubstepCapMs,
            final boolean physicsAutoFreezeSuspects,
            final int physicsSoftFreezeTicks,
            final int physicsMaxStepDivisor,
            final boolean physicsStationaryJamGuardEnabled,
            final int physicsStationaryJamMinCollisions,
            final int physicsStationaryJamSustainTicks,
            final int physicsStationaryJamSoftFreezeTicks,
            final boolean chunkLeakGuardEnabled,
            final boolean aviationGuardsEnabled,
            final boolean itemIsolationEnabled,
            final boolean skipEntityCollisions,
            final boolean skipSubLevelBlockCollision,
            final boolean collisionGuardEnabled,
            final boolean guardNonFiniteMotion,
            final double maxMotionSpeed,
            final boolean pruneToPlotBounds,
            final int maxLocalBlockScanVolume,
            final boolean skipPrimedTntSubLevelCollision,
            final boolean artOfForgingDragonMistGuard,
            final boolean areaEffectCloudChunkCapEnabled,
            final int maxAreaEffectCloudsPerChunk,
            final int maxTrackedWarningKeys,
            final int warnEveryNOccurrences,
            final boolean trackBypassCounters
    ) {
        this(
                lifecycleEnabled,
                yieldToSableBetterTps,
                freezeVoidSubLevels,
                voidFreezeDepthBelowMinY,
                holdingThrashBackoffEnabled,
                softAltitudeCeilingEnabled,
                softAltitudeCeilingY,
                zeroBoundsGuardEnabled,
                stripHardcodedDsync,
                physicsWatchdogEnabled,
                physicsAlertMs,
                physicsProtectMs,
                physicsSustainTicks,
                physicsSingleSubstepCapMs,
                physicsAutoFreezeSuspects,
                physicsSoftFreezeTicks,
                physicsMaxStepDivisor,
                physicsStationaryJamGuardEnabled,
                physicsStationaryJamMinCollisions,
                physicsStationaryJamSustainTicks,
                physicsStationaryJamSoftFreezeTicks,
                true,
                DEFAULT_UNMANNED_POWERED_JAM_COLLISIONS,
                DEFAULT_UNMANNED_POWERED_JAM_SUSTAIN_TICKS,
                DEFAULT_UNMANNED_POWERED_JAM_SOFT_FREEZE_TICKS,
                DEFAULT_UNMANNED_POWERED_JAM_PLAYER_RADIUS,
                chunkLeakGuardEnabled,
                aviationGuardsEnabled,
                itemIsolationEnabled,
                skipEntityCollisions,
                skipSubLevelBlockCollision,
                collisionGuardEnabled,
                guardNonFiniteMotion,
                maxMotionSpeed,
                pruneToPlotBounds,
                maxLocalBlockScanVolume,
                skipPrimedTntSubLevelCollision,
                artOfForgingDragonMistGuard,
                areaEffectCloudChunkCapEnabled,
                maxAreaEffectCloudsPerChunk,
                maxTrackedWarningKeys,
                warnEveryNOccurrences,
                trackBypassCounters
        );
    }

    /** Backwards-compatible 34-arg constructor (defaults stationary jam guard to safe values). */
    public SableGuardConfig(
            final boolean lifecycleEnabled,
            final boolean yieldToSableBetterTps,
            final boolean freezeVoidSubLevels,
            final double voidFreezeDepthBelowMinY,
            final boolean holdingThrashBackoffEnabled,
            final boolean softAltitudeCeilingEnabled,
            final double softAltitudeCeilingY,
            final boolean zeroBoundsGuardEnabled,
            final boolean stripHardcodedDsync,
            final boolean physicsWatchdogEnabled,
            final double physicsAlertMs,
            final double physicsProtectMs,
            final int physicsSustainTicks,
            final double physicsSingleSubstepCapMs,
            final boolean physicsAutoFreezeSuspects,
            final int physicsSoftFreezeTicks,
            final int physicsMaxStepDivisor,
            final boolean chunkLeakGuardEnabled,
            final boolean aviationGuardsEnabled,
            final boolean itemIsolationEnabled,
            final boolean skipEntityCollisions,
            final boolean skipSubLevelBlockCollision,
            final boolean collisionGuardEnabled,
            final boolean guardNonFiniteMotion,
            final double maxMotionSpeed,
            final boolean pruneToPlotBounds,
            final int maxLocalBlockScanVolume,
            final boolean skipPrimedTntSubLevelCollision,
            final boolean artOfForgingDragonMistGuard,
            final boolean areaEffectCloudChunkCapEnabled,
            final int maxAreaEffectCloudsPerChunk,
            final int maxTrackedWarningKeys,
            final int warnEveryNOccurrences,
            final boolean trackBypassCounters
    ) {
        this(
                lifecycleEnabled,
                yieldToSableBetterTps,
                freezeVoidSubLevels,
                voidFreezeDepthBelowMinY,
                holdingThrashBackoffEnabled,
                softAltitudeCeilingEnabled,
                softAltitudeCeilingY,
                zeroBoundsGuardEnabled,
                stripHardcodedDsync,
                physicsWatchdogEnabled,
                physicsAlertMs,
                physicsProtectMs,
                physicsSustainTicks,
                physicsSingleSubstepCapMs,
                physicsAutoFreezeSuspects,
                physicsSoftFreezeTicks,
                physicsMaxStepDivisor,
                true,
                DEFAULT_STATIONARY_JAM_COLLISIONS,
                DEFAULT_STATIONARY_JAM_SUSTAIN_TICKS,
                DEFAULT_STATIONARY_JAM_SOFT_FREEZE_TICKS,
                chunkLeakGuardEnabled,
                aviationGuardsEnabled,
                itemIsolationEnabled,
                skipEntityCollisions,
                skipSubLevelBlockCollision,
                collisionGuardEnabled,
                guardNonFiniteMotion,
                maxMotionSpeed,
                pruneToPlotBounds,
                maxLocalBlockScanVolume,
                skipPrimedTntSubLevelCollision,
                artOfForgingDragonMistGuard,
                areaEffectCloudChunkCapEnabled,
                maxAreaEffectCloudsPerChunk,
                maxTrackedWarningKeys,
                warnEveryNOccurrences,
                trackBypassCounters
        );
    }

    /** Backwards-compatible 25-arg constructor (defaults physicsWatchdog to enabled safe thresholds). */
    public SableGuardConfig(
            final boolean lifecycleEnabled,
            final boolean yieldToSableBetterTps,
            final boolean freezeVoidSubLevels,
            final double voidFreezeDepthBelowMinY,
            final boolean holdingThrashBackoffEnabled,
            final boolean softAltitudeCeilingEnabled,
            final double softAltitudeCeilingY,
            final boolean zeroBoundsGuardEnabled,
            final boolean stripHardcodedDsync,
            final boolean chunkLeakGuardEnabled,
            final boolean itemIsolationEnabled,
            final boolean skipEntityCollisions,
            final boolean skipSubLevelBlockCollision,
            final boolean collisionGuardEnabled,
            final boolean guardNonFiniteMotion,
            final double maxMotionSpeed,
            final boolean pruneToPlotBounds,
            final int maxLocalBlockScanVolume,
            final boolean skipPrimedTntSubLevelCollision,
            final boolean artOfForgingDragonMistGuard,
            final boolean areaEffectCloudChunkCapEnabled,
            final int maxAreaEffectCloudsPerChunk,
            final int maxTrackedWarningKeys,
            final int warnEveryNOccurrences,
            final boolean trackBypassCounters
    ) {
        this(
                lifecycleEnabled,
                yieldToSableBetterTps,
                freezeVoidSubLevels,
                voidFreezeDepthBelowMinY,
                holdingThrashBackoffEnabled,
                softAltitudeCeilingEnabled,
                softAltitudeCeilingY,
                zeroBoundsGuardEnabled,
                stripHardcodedDsync,
                true,
                DEFAULT_PHYSICS_ALERT_MS,
                DEFAULT_PHYSICS_PROTECT_MS,
                DEFAULT_PHYSICS_SUSTAIN_TICKS,
                DEFAULT_PHYSICS_SINGLE_SUBSTEP_CAP_MS,
                true,
                DEFAULT_PHYSICS_SOFT_FREEZE_TICKS,
                DEFAULT_PHYSICS_MAX_STEP_DIVISOR,
                chunkLeakGuardEnabled,
                true,
                itemIsolationEnabled,
                skipEntityCollisions,
                skipSubLevelBlockCollision,
                collisionGuardEnabled,
                guardNonFiniteMotion,
                maxMotionSpeed,
                pruneToPlotBounds,
                maxLocalBlockScanVolume,
                skipPrimedTntSubLevelCollision,
                artOfForgingDragonMistGuard,
                areaEffectCloudChunkCapEnabled,
                maxAreaEffectCloudsPerChunk,
                maxTrackedWarningKeys,
                warnEveryNOccurrences,
                trackBypassCounters
        );
    }

    /** Backwards-compatible 24-arg constructor (defaults stripHardcodedDsync = true). */
    public SableGuardConfig(
            final boolean lifecycleEnabled,
            final boolean yieldToSableBetterTps,
            final boolean freezeVoidSubLevels,
            final double voidFreezeDepthBelowMinY,
            final boolean holdingThrashBackoffEnabled,
            final boolean softAltitudeCeilingEnabled,
            final double softAltitudeCeilingY,
            final boolean zeroBoundsGuardEnabled,
            final boolean chunkLeakGuardEnabled,
            final boolean itemIsolationEnabled,
            final boolean skipEntityCollisions,
            final boolean skipSubLevelBlockCollision,
            final boolean collisionGuardEnabled,
            final boolean guardNonFiniteMotion,
            final double maxMotionSpeed,
            final boolean pruneToPlotBounds,
            final int maxLocalBlockScanVolume,
            final boolean skipPrimedTntSubLevelCollision,
            final boolean artOfForgingDragonMistGuard,
            final boolean areaEffectCloudChunkCapEnabled,
            final int maxAreaEffectCloudsPerChunk,
            final int maxTrackedWarningKeys,
            final int warnEveryNOccurrences,
            final boolean trackBypassCounters
    ) {
        this(
                lifecycleEnabled,
                yieldToSableBetterTps,
                freezeVoidSubLevels,
                voidFreezeDepthBelowMinY,
                holdingThrashBackoffEnabled,
                softAltitudeCeilingEnabled,
                softAltitudeCeilingY,
                zeroBoundsGuardEnabled,
                true,
                chunkLeakGuardEnabled,
                itemIsolationEnabled,
                skipEntityCollisions,
                skipSubLevelBlockCollision,
                collisionGuardEnabled,
                guardNonFiniteMotion,
                maxMotionSpeed,
                pruneToPlotBounds,
                maxLocalBlockScanVolume,
                skipPrimedTntSubLevelCollision,
                artOfForgingDragonMistGuard,
                areaEffectCloudChunkCapEnabled,
                maxAreaEffectCloudsPerChunk,
                maxTrackedWarningKeys,
                warnEveryNOccurrences,
                trackBypassCounters
        );
    }

    /** Backwards-compatible 18-arg constructor for existing tests/callers. */
    public SableGuardConfig(
            final boolean lifecycleEnabled,
            final boolean yieldToSableBetterTps,
            final boolean chunkLeakGuardEnabled,
            final boolean itemIsolationEnabled,
            final boolean skipEntityCollisions,
            final boolean skipSubLevelBlockCollision,
            final boolean collisionGuardEnabled,
            final boolean guardNonFiniteMotion,
            final double maxMotionSpeed,
            final boolean pruneToPlotBounds,
            final int maxLocalBlockScanVolume,
            final boolean skipPrimedTntSubLevelCollision,
            final boolean artOfForgingDragonMistGuard,
            final boolean areaEffectCloudChunkCapEnabled,
            final int maxAreaEffectCloudsPerChunk,
            final int maxTrackedWarningKeys,
            final int warnEveryNOccurrences,
            final boolean trackBypassCounters
    ) {
        this(
                lifecycleEnabled,
                yieldToSableBetterTps,
                false,
                DEFAULT_VOID_FREEZE_DEPTH,
                true,
                true,
                DEFAULT_SOFT_ALTITUDE_CEILING_Y,
                true,
                true,
                chunkLeakGuardEnabled,
                itemIsolationEnabled,
                skipEntityCollisions,
                skipSubLevelBlockCollision,
                collisionGuardEnabled,
                guardNonFiniteMotion,
                maxMotionSpeed,
                pruneToPlotBounds,
                maxLocalBlockScanVolume,
                skipPrimedTntSubLevelCollision,
                artOfForgingDragonMistGuard,
                areaEffectCloudChunkCapEnabled,
                maxAreaEffectCloudsPerChunk,
                maxTrackedWarningKeys,
                warnEveryNOccurrences,
                trackBypassCounters
        );
    }

    public static SableGuardConfig defaults() {
        return new SableGuardConfig(
                true,
                true,
                false,
                DEFAULT_VOID_FREEZE_DEPTH,
                true,
                true,
                DEFAULT_SOFT_ALTITUDE_CEILING_Y,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                DEFAULT_MAX_MOTION_SPEED,
                true,
                DEFAULT_MAX_LOCAL_BLOCK_SCAN_VOLUME,
                false,
                false,
                false,
                DEFAULT_MAX_AREA_EFFECT_CLOUDS_PER_CHUNK,
                512,
                100,
                false
        );
    }

    public boolean isVoidSubLevelFreezeActive() {
        return lifecycleEnabled && freezeVoidSubLevels;
    }

    public boolean isHoldingThrashBackoffActive() {
        return lifecycleEnabled && holdingThrashBackoffEnabled;
    }

    public boolean isSoftAltitudeCeilingActive() {
        return lifecycleEnabled && softAltitudeCeilingEnabled;
    }

    public boolean isZeroBoundsGuardActive() {
        return lifecycleEnabled && zeroBoundsGuardEnabled;
    }

    public boolean isStripHardcodedDsyncActive() {
        return lifecycleEnabled && stripHardcodedDsync;
    }

    public boolean isPhysicsWatchdogActive() {
        return lifecycleEnabled && physicsWatchdogEnabled;
    }

    public boolean isStationaryJamGuardActive() {
        return lifecycleEnabled && physicsWatchdogEnabled && physicsStationaryJamGuardEnabled;
    }

    public boolean isUnmannedPoweredJamGuardActive() {
        return lifecycleEnabled && physicsWatchdogEnabled && physicsUnmannedPoweredJamGuardEnabled;
    }

    public boolean isEntityCollisionSkipActive() {
        return itemIsolationEnabled && skipEntityCollisions;
    }

    public boolean isSubLevelBlockCollisionSkipActive() {
        return itemIsolationEnabled && skipSubLevelBlockCollision;
    }

    public boolean isNonFiniteMotionGuardActive() {
        return collisionGuardEnabled && guardNonFiniteMotion;
    }

    public boolean isMotionSpeedLimitActive() {
        return collisionGuardEnabled && maxMotionSpeed > 0.0D;
    }

    public boolean isPlotBoundsPruningActive() {
        return collisionGuardEnabled && pruneToPlotBounds;
    }

    public boolean isPrimedTntCollisionSkipActive() {
        return collisionGuardEnabled && skipPrimedTntSubLevelCollision;
    }
}
