package dev.cerdavia.sableserverguard.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class ConfigManagerTest {
    @Test
    void createsCommentedDefaultConfigAndReloadsIdentically(@TempDir final Path tempDir) throws Exception {
        final Path path = tempDir.resolve("sable_server_guard.toml");
        final SableGuardConfig first = ConfigManager.loadFrom(path);

        assertTrue(Files.exists(path));
        assertEquals(SableGuardConfig.defaults(), first);
        assertTrue(first.chunkLeakGuardEnabled());
        assertTrue(first.aviationGuardsEnabled());
        assertTrue(first.softAltitudeCeilingEnabled());
        assertEquals(SableGuardConfig.DEFAULT_SOFT_ALTITUDE_CEILING_Y, first.softAltitudeCeilingY());
        assertTrue(first.zeroBoundsGuardEnabled());
        assertTrue(first.physicsWatchdogEnabled());
        assertEquals(SableGuardConfig.DEFAULT_PHYSICS_ALERT_MS, first.physicsAlertMs());
        assertEquals(SableGuardConfig.DEFAULT_PHYSICS_PROTECT_MS, first.physicsProtectMs());
        assertEquals(SableGuardConfig.DEFAULT_PHYSICS_MAX_STEP_DIVISOR, first.physicsMaxStepDivisor());
        assertTrue(first.physicsStationaryJamGuardEnabled());
        assertEquals(SableGuardConfig.DEFAULT_STATIONARY_JAM_COLLISIONS, first.physicsStationaryJamMinCollisions());
        assertEquals(SableGuardConfig.DEFAULT_STATIONARY_JAM_SUSTAIN_TICKS, first.physicsStationaryJamSustainTicks());
        assertEquals(SableGuardConfig.DEFAULT_STATIONARY_JAM_SOFT_FREEZE_TICKS, first.physicsStationaryJamSoftFreezeTicks());
        assertTrue(first.physicsUnmannedPoweredJamGuardEnabled());
        assertEquals(SableGuardConfig.DEFAULT_UNMANNED_POWERED_JAM_COLLISIONS, first.physicsUnmannedPoweredJamMinCollisions());
        assertEquals(SableGuardConfig.DEFAULT_UNMANNED_POWERED_JAM_SUSTAIN_TICKS, first.physicsUnmannedPoweredJamSustainTicks());
        assertEquals(SableGuardConfig.DEFAULT_UNMANNED_POWERED_JAM_SOFT_FREEZE_TICKS, first.physicsUnmannedPoweredJamSoftFreezeTicks());
        assertEquals(SableGuardConfig.DEFAULT_UNMANNED_POWERED_JAM_PLAYER_RADIUS, first.physicsUnmannedPoweredJamPlayerRadius());
        assertFalse(first.artOfForgingDragonMistGuard());
        assertFalse(first.areaEffectCloudChunkCapEnabled());
        assertEquals(SableGuardConfig.DEFAULT_MAX_AREA_EFFECT_CLOUDS_PER_CHUNK, first.maxAreaEffectCloudsPerChunk());

        final SableGuardConfig second = ConfigManager.loadFrom(path);
        assertEquals(first, second);
    }

    @Test
    void upgradesLegacy100ConfigWithoutOverwritingUserSettings(@TempDir final Path tempDir) throws Exception {
        final Path path = tempDir.resolve("legacy_100.toml");
        Files.writeString(path, """
                [lifecycle]
                enabled = true
                yieldToSableBetterTps = true

                [itemIsolation]
                enabled = true
                skipEntityCollisions = true
                skipSubLevelBlockCollision = false

                [diagnostics]
                maxTrackedWarningKeys = 1024
                warnEveryNOccurrences = 50
                trackBypassCounters = true
                """);

        final SableGuardConfig cfg = ConfigManager.loadFrom(path);
        assertFalse(cfg.skipSubLevelBlockCollision());
        assertEquals(1024, cfg.maxTrackedWarningKeys());
        assertEquals(50, cfg.warnEveryNOccurrences());
        assertTrue(cfg.trackBypassCounters());

        // New sections auto-populated with safe defaults
        assertTrue(cfg.softAltitudeCeilingEnabled());
        assertEquals(SableGuardConfig.DEFAULT_SOFT_ALTITUDE_CEILING_Y, cfg.softAltitudeCeilingY());
        assertTrue(cfg.zeroBoundsGuardEnabled());
        assertTrue(cfg.chunkLeakGuardEnabled());
        assertTrue(cfg.collisionGuardEnabled());
        assertTrue(cfg.guardNonFiniteMotion());
        assertEquals(SableGuardConfig.DEFAULT_MAX_MOTION_SPEED, cfg.maxMotionSpeed());
        assertTrue(cfg.pruneToPlotBounds());
        assertEquals(SableGuardConfig.DEFAULT_MAX_LOCAL_BLOCK_SCAN_VOLUME, cfg.maxLocalBlockScanVolume());
        assertFalse(cfg.skipPrimedTntSubLevelCollision());
        assertFalse(cfg.artOfForgingDragonMistGuard());
        assertFalse(cfg.areaEffectCloudChunkCapEnabled());
        assertEquals(SableGuardConfig.DEFAULT_MAX_AREA_EFFECT_CLOUDS_PER_CHUNK, cfg.maxAreaEffectCloudsPerChunk());

        final String written = Files.readString(path);
        assertTrue(written.contains("[physicsWatchdog]"));
        assertTrue(written.contains("stationaryJamGuardEnabled"));
        assertTrue(written.contains("unmannedPoweredJamGuardEnabled"));
        assertTrue(written.contains("[chunkLeakGuard]"));
        assertTrue(written.contains("[aviationGuards]"));
        assertTrue(written.contains("[collisionGuard]"));
        assertTrue(written.contains("[optionalGuards]"));
    }

    @Test
    void parsesCustomValuesAndClampsBounds(@TempDir final Path tempDir) throws Exception {
        final Path path = tempDir.resolve("custom.toml");
        Files.writeString(path, """
                [lifecycle]
                enabled = true
                yieldToSableBetterTps = false

                [chunkLeakGuard]
                enabled = false

                [itemIsolation]
                enabled = true
                skipEntityCollisions = true
                skipSubLevelBlockCollision = false

                [collisionGuard]
                enabled = true
                guardNonFiniteMotion = true
                maxMotionSpeed = -5.0
                pruneToPlotBounds = false
                maxLocalBlockScanVolume = 10
                skipPrimedTntSubLevelCollision = true

                [optionalGuards]
                artOfForgingDragonMistGuard = true
                areaEffectCloudChunkCapEnabled = true
                maxAreaEffectCloudsPerChunk = 1

                [diagnostics]
                maxTrackedWarningKeys = 5
                warnEveryNOccurrences = 0
                trackBypassCounters = true
                """);

        final SableGuardConfig cfg = ConfigManager.loadFrom(path);
        assertTrue(cfg.lifecycleEnabled());
        assertFalse(cfg.yieldToSableBetterTps());
        assertFalse(cfg.chunkLeakGuardEnabled());
        assertTrue(cfg.isEntityCollisionSkipActive());
        assertFalse(cfg.isSubLevelBlockCollisionSkipActive());
        assertTrue(cfg.collisionGuardEnabled());
        assertEquals(SableGuardConfig.MIN_MOTION_SPEED, cfg.maxMotionSpeed());
        assertFalse(cfg.isMotionSpeedLimitActive());
        assertFalse(cfg.isPlotBoundsPruningActive());
        assertEquals(SableGuardConfig.MIN_LOCAL_BLOCK_SCAN_VOLUME, cfg.maxLocalBlockScanVolume());
        assertTrue(cfg.isPrimedTntCollisionSkipActive());
        assertTrue(cfg.artOfForgingDragonMistGuard());
        assertTrue(cfg.areaEffectCloudChunkCapEnabled());
        assertEquals(SableGuardConfig.MIN_AREA_EFFECT_CLOUDS_PER_CHUNK, cfg.maxAreaEffectCloudsPerChunk());
        assertEquals(SableGuardConfig.MIN_WARNING_KEYS, cfg.maxTrackedWarningKeys());
        assertEquals(SableGuardConfig.MIN_WARN_CADENCE, cfg.warnEveryNOccurrences());
        assertTrue(cfg.trackBypassCounters());
    }

    @Test
    void fallsBackToDefaultsOnCorruptToml(@TempDir final Path tempDir) throws Exception {
        final Path path = tempDir.resolve("broken.toml");
        Files.writeString(path, "[lifecycle\nthis is not valid toml ====");

        final SableGuardConfig cfg = ConfigManager.loadOrDefault(path);
        assertEquals(SableGuardConfig.defaults(), cfg);
    }
}
