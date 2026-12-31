package dev.cerdavia.sableserverguard.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.FileNotFoundAction;
import com.electronwill.nightconfig.core.io.WritingMode;
import com.electronwill.nightconfig.toml.TomlFormat;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ConfigManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("SableServerGuard");
    public static final String FILE_NAME = "sable_server_guard.toml";

    private static volatile SableGuardConfig active;
    private static volatile Path activePath;

    private ConfigManager() {
    }

    public static SableGuardConfig get() {
        final SableGuardConfig current = active;
        return current != null ? current : initialize();
    }

    public static Path configPath() {
        final Path path = activePath;
        return path != null ? path : defaultPath();
    }

    private static Path defaultPath() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
    }

    private static synchronized SableGuardConfig initialize() {
        if (active == null) {
            final Path path = defaultPath();
            activePath = path;
            active = loadOrDefault(path);
            GuardDiagnostics.configure(active);
        }
        return active;
    }

    public static synchronized SableGuardConfig reload() {
        final Path path = configPath();
        final SableGuardConfig loaded = loadOrDefault(path);
        active = loaded;
        GuardDiagnostics.configure(loaded);
        return loaded;
    }

    public static synchronized void overrideForTests(final SableGuardConfig config) {
        active = config;
        GuardDiagnostics.configure(config);
    }

    public static SableGuardConfig loadOrDefault(final Path path) {
        try {
            return loadFrom(path);
        } catch (final RuntimeException ex) {
            LOGGER.error("Invalid configuration in {}, falling back to defaults", path, ex);
            return SableGuardConfig.defaults();
        }
    }

    public static SableGuardConfig loadFrom(final Path path) {
        final TomlFormat format = TomlFormat.instance();
        final boolean existed = Files.exists(path);
        final CommentedConfig root = existed
                ? format.createParser().parse(path, FileNotFoundAction.THROW_ERROR)
                : TomlFormat.newConfig(LinkedHashMap::new);

        final SableGuardConfig defaults = SableGuardConfig.defaults();
        boolean dirty = !existed;

        final CommentedConfig lifecycle = ensureSection(root, "lifecycle",
                "Lifecycle crash protection for Sable plots, containers, heatmaps, rigid-body handles, and block-entity tickers.");
        dirty |= ensureDefault(lifecycle, "enabled", defaults.lifecycleEnabled(),
                "Enable lifecycle crash protection mixins (requires restart to change mixin loading).");
        dirty |= ensureDefault(lifecycle, "yieldToSableBetterTps", defaults.yieldToSableBetterTps(),
                "Automatically yield overlapping container/holding-map/collision-prune mixins when SableBetterTPS is installed (requires restart).");
        dirty |= ensureDefault(lifecycle, "freezeVoidSubLevels", defaults.freezeVoidSubLevels(),
                "Freeze physics and zero velocity for sub-levels fallen deep below world minBuildHeight (hot-reloadable; prevents void physics thrashing without deleting ships).");
        dirty |= ensureDefault(lifecycle, "voidFreezeDepthBelowMinY", defaults.voidFreezeDepthBelowMinY(),
                "Depth in blocks below level minBuildHeight at which void-fallen sub-levels freeze [0.0..4096.0] (default 32.0 => y < -96 in Overworld; hot-reloadable).");
        dirty |= ensureDefault(lifecycle, "holdingThrashBackoffEnabled", defaults.holdingThrashBackoffEnabled(),
                "Apply bounded exponential reload cooldowns (10s..120s) to holding sub-levels that fail to load or repeatedly unload/reload rapidly (hot-reloadable).");
        dirty |= ensureDefault(lifecycle, "softAltitudeCeilingEnabled", defaults.softAltitudeCeilingEnabled(),
                "Smoothly arrest upward flight above softAltitudeCeilingY instead of letting ships hit Sable's destructive sub_level_remove_max ceiling (hot-reloadable).");
        dirty |= ensureDefault(lifecycle, "softAltitudeCeilingY", defaults.softAltitudeCeilingY(),
                "Maximum boundingBox.maxY before non-destructive upward braking engages [256.0..100000.0] (default 768.0; hot-reloadable).");
        dirty |= ensureDefault(lifecycle, "zeroBoundsGuardEnabled", defaults.zeroBoundsGuardEnabled(),
                "Sync global bounding boxes immediately after SubLevelAssemblyHelper.assembleBlocks and guard against zero-bounds mis-unloads into chunk [-1, -1] (hot-reloadable).");
        dirty |= ensureDefault(lifecycle, "stripHardcodedDsync", defaults.stripHardcodedDsync(),
                "Strip hardcoded StandardOpenOption.DSYNC from Sable SubLevelStorageFile FileChannel.open() so sub-level region writes respect OS page cache instead of blocking the server thread for 2-5s on shared storage (applies to newly opened files; restart for existing files).");

        final CommentedConfig physicsWatchdog = ensureSection(root, "physicsWatchdog",
                "Real-time Rapier3D physics step watchdog: detects jammed/overloaded sub-levels, alerts OPs and nearby players, and applies non-destructive protection (substep reduction, targeted soft-freeze, and bounded step pacing; all keys hot-reloadable).");
        dirty |= ensureDefault(physicsWatchdog, "enabled", defaults.physicsWatchdogEnabled(),
                "Enable per-dimension Rapier physics step monitoring, culprit alerting, and non-destructive overload protection (hot-reloadable).");
        dirty |= ensureDefault(physicsWatchdog, "alertMs", defaults.physicsAlertMs(),
                "Rolling physics step EMA (ms/tick) threshold to enter Tier 1 (drop to 1 substep & emit culprit alerts) [1.0..200.0] (default 12.0).");
        dirty |= ensureDefault(physicsWatchdog, "protectMs", defaults.physicsProtectMs(),
                "Rolling physics step EMA (ms/tick) threshold to enter Tier 2 (soft-freeze top jammed suspects & pace steps) [2.0..250.0] (default 18.0).");
        dirty |= ensureDefault(physicsWatchdog, "sustainTicks", defaults.physicsSustainTicks(),
                "Consecutive over-budget physics ticks required before escalating a protection tier [5..600] (default 40 = 2s).");
        dirty |= ensureDefault(physicsWatchdog, "singleSubstepCapMs", defaults.physicsSingleSubstepCapMs(),
                "If a single substep exceeds this wall-clock duration (ms), skip remaining substeps on the same tick [5.0..200.0] (default 25.0).");
        dirty |= ensureDefault(physicsWatchdog, "autoFreezeSuspects", defaults.physicsAutoFreezeSuspects(),
                "Non-destructively soft-freeze the highest-scoring jammed/colliding suspect sub-level(s) in Tier 2+ (zeros velocity, pauses forces/wakeUps, never deletes ships).");
        dirty |= ensureDefault(physicsWatchdog, "softFreezeTicks", defaults.physicsSoftFreezeTicks(),
                "Duration in ticks of an automatic temporary soft-freeze before auto-probing recovery [20..6000] (default 100 = 5s).");
        dirty |= ensureDefault(physicsWatchdog, "maxStepDivisor", defaults.physicsMaxStepDivisor(),
                "Maximum physics step pacing divisor under severe Tier 3 overload (1=disabled, 2=10Hz, 4=5Hz) [1..8] (default 4).");
        dirty |= ensureDefault(physicsWatchdog, "stationaryJamGuardEnabled", defaults.physicsStationaryJamGuardEnabled(),
                "Targeted non-destructive soft-freeze for parked/stationary sub-levels (v<0.05, w<0.05, forceGroups==0) that continuously emit high collision counts even when dimension EMA is below alertMs; immediately unfreezes on plot block change (hot-reloadable).");
        dirty |= ensureDefault(physicsWatchdog, "stationaryJamMinCollisions", defaults.physicsStationaryJamMinCollisions(),
                "Minimum per-tick Rapier collision pairs on a stationary zero-force sub-level to count toward stationary-jam soft-freeze [4..1000] (default 32).");
        dirty |= ensureDefault(physicsWatchdog, "stationaryJamSustainTicks", defaults.physicsStationaryJamSustainTicks(),
                "Consecutive ticks a stationary sub-level must stay at/above stationaryJamMinCollisions before targeted soft-freeze [10..1200] (default 60 = 3s).");
        dirty |= ensureDefault(physicsWatchdog, "stationaryJamSoftFreezeTicks", defaults.physicsStationaryJamSoftFreezeTicks(),
                "Duration in ticks of a stationary-jam targeted soft-freeze before probing recovery [40..6000] (default 200 = 10s).");
        dirty |= ensureDefault(physicsWatchdog, "unmannedPoweredJamGuardEnabled", defaults.physicsUnmannedPoweredJamGuardEnabled(),
                "Targeted non-destructive soft-freeze for unmanned powered sub-levels (v<0.05, w<0.05, forceGroups>0, no nearby player) that continuously grind against terrain/bodies; immediately unfreezes when a player approaches within unmannedPoweredJamPlayerRadius or a plot block changes (hot-reloadable).");
        dirty |= ensureDefault(physicsWatchdog, "unmannedPoweredJamMinCollisions", defaults.physicsUnmannedPoweredJamMinCollisions(),
                "Minimum per-tick Rapier collision pairs on an unmanned powered sub-level to count toward soft-freeze [4..1000] (default 32).");
        dirty |= ensureDefault(physicsWatchdog, "unmannedPoweredJamSustainTicks", defaults.physicsUnmannedPoweredJamSustainTicks(),
                "Consecutive ticks an unmanned powered sub-level must stay jammed before targeted soft-freeze [10..1200] (default 120 = 6s).");
        dirty |= ensureDefault(physicsWatchdog, "unmannedPoweredJamSoftFreezeTicks", defaults.physicsUnmannedPoweredJamSoftFreezeTicks(),
                "Duration in ticks of an unmanned powered-jam targeted soft-freeze before probing recovery [40..6000] (default 600 = 30s).");
        dirty |= ensureDefault(physicsWatchdog, "unmannedPoweredJamPlayerRadius", defaults.physicsUnmannedPoweredJamPlayerRadius(),
                "Player distance in blocks within which a powered sub-level is considered manned (exempt from unmanned soft-freeze and instantaneously unfrozen upon player approach) [8.0..256.0] (default 48.0).");

        final CommentedConfig chunkLeakGuard = ensureSection(root, "chunkLeakGuard",
                "Non-loading chunk read guards that prevent perpetual Ticket[unknown 33] (23x23 = 529 chunk) leaks in Create / Simulated / Aeronautics.");
        dirty |= ensureDefault(chunkLeakGuard, "enabled", defaults.chunkLeakGuardEnabled(),
                "Enable non-loading chunk read guard mixins for Simulated lodestones, Create controlled contraptions, and Aeronautics propeller bearings (requires restart).");

        final CommentedConfig aviationGuards = ensureSection(root, "aviationGuards",
                "Aviation compatibility and physics protections (requires restart).");
        dirty |= ensureDefault(aviationGuards, "enabled", defaults.aviationGuardsEnabled(),
                "Enable magnet, engine, rope, laser and kinetic guards. Physics tickets and soft braking also require chunkLeakGuard.enabled.");

        final CommentedConfig itemIsolation = ensureSection(root, "itemIsolation",
                "ItemEntity collision isolation to prevent O(N^2 * K) SubLevelInclusiveLevelEntityGetter lag spikes.");
        dirty |= ensureDefault(itemIsolation, "enabled", defaults.itemIsolationEnabled(),
                "Enable ItemEntity isolation mixins (requires restart to change mixin loading).");
        dirty |= ensureDefault(itemIsolation, "skipEntityCollisions", defaults.skipEntityCollisions(),
                "Skip EntityGetter.getEntityCollisions for ItemEntity (hot-reloadable; preserves blocks, world border, merging, pickup, hoppers).");
        dirty |= ensureDefault(itemIsolation, "skipSubLevelBlockCollision", defaults.skipSubLevelBlockCollision(),
                "Skip Sable SubLevelEntityCollision.collide for ItemEntity (hot-reloadable; disable if items must rest on moving ship decks or when SableBetterTPS is used).");

        final CommentedConfig collisionGuard = ensureSection(root, "collisionGuard",
                "SubLevelEntityCollision sweep pruning and extreme-motion circuit breakers for all entities.");
        dirty |= ensureDefault(collisionGuard, "enabled", defaults.collisionGuardEnabled(),
                "Enable collision guard mixins (requires restart to change mixin loading).");
        dirty |= ensureDefault(collisionGuard, "guardNonFiniteMotion", defaults.guardNonFiniteMotion(),
                "Bypass SubLevelEntityCollision.collide if requested or inherited motion contains NaN/Infinity (hot-reloadable; stays active with SableBetterTPS).");
        dirty |= ensureDefault(collisionGuard, "maxMotionSpeed", defaults.maxMotionSpeed(),
                "Bypass SubLevelEntityCollision.collide when motion exceeds this speed in blocks/tick; 0 disables [0.0..10000.0] (hot-reloadable; stays active with SableBetterTPS).");
        dirty |= ensureDefault(collisionGuard, "pruneToPlotBounds", defaults.pruneToPlotBounds(),
                "Intersect SubLevelEntityCollision block scans with exact loaded LevelPlot chunk bounds (hot-reloadable; yields automatically to SableBetterTPS).");
        dirty |= ensureDefault(collisionGuard, "maxLocalBlockScanVolume", defaults.maxLocalBlockScanVolume(),
                "Hard cap on total local blocks scanned per substep after plot pruning [1024..10000000] (hot-reloadable; yields automatically to SableBetterTPS).");
        dirty |= ensureDefault(collisionGuard, "skipPrimedTntSubLevelCollision", defaults.skipPrimedTntSubLevelCollision(),
                "Emergency toggle: skip SubLevelEntityCollision.collide for PrimedTnt (hot-reloadable; default false since plot pruning prevents TNT sweep hangs).");

        final CommentedConfig optionalGuards = ensureSection(root, "optionalGuards",
                "Optional non-Sable server safeguards (disabled by default for standalone Sable deployments; opt-in as needed).");
        dirty |= ensureDefault(optionalGuards, "artOfForgingDragonMistGuard", defaults.artOfForgingDragonMistGuard(),
                "Prevent Art of Forging's DragonMistEffect from recursively spawning exponential AreaEffectClouds via indirect/cloud damage (requires restart; skipped automatically if art_of_forging is absent).");
        dirty |= ensureDefault(optionalGuards, "areaEffectCloudChunkCapEnabled", defaults.areaEffectCloudChunkCapEnabled(),
                "Enforce an O(1) per-chunk ceiling on live and disk-loaded AreaEffectCloud entities to prevent watchdog hangs (hot-reloadable).");
        dirty |= ensureDefault(optionalGuards, "maxAreaEffectCloudsPerChunk", defaults.maxAreaEffectCloudsPerChunk(),
                "Maximum live AreaEffectCloud entities allowed per chunk when areaEffectCloudChunkCapEnabled = true [4..1024] (hot-reloadable).");

        final CommentedConfig diagnostics = ensureSection(root, "diagnostics",
                "Bounded diagnostics and optional counters for /sableguard status.");
        dirty |= ensureDefault(diagnostics, "maxTrackedWarningKeys", defaults.maxTrackedWarningKeys(),
                "Maximum unique warning keys kept in bounded LRU rate-limiter [32..16384].");
        dirty |= ensureDefault(diagnostics, "warnEveryNOccurrences", defaults.warnEveryNOccurrences(),
                "Emit a warning on the 1st occurrence and every N occurrences thereafter [1..100000].");
        dirty |= ensureDefault(diagnostics, "trackBypassCounters", defaults.trackBypassCounters(),
                "Track hot-path bypass and prune counters for /sableguard status (hot-reloadable).");

        final SableGuardConfig parsed = new SableGuardConfig(
                readBoolean(lifecycle, "enabled", defaults.lifecycleEnabled()),
                readBoolean(lifecycle, "yieldToSableBetterTps", defaults.yieldToSableBetterTps()),
                readBoolean(lifecycle, "freezeVoidSubLevels", defaults.freezeVoidSubLevels()),
                readDouble(lifecycle, "voidFreezeDepthBelowMinY", defaults.voidFreezeDepthBelowMinY()),
                readBoolean(lifecycle, "holdingThrashBackoffEnabled", defaults.holdingThrashBackoffEnabled()),
                readBoolean(lifecycle, "softAltitudeCeilingEnabled", defaults.softAltitudeCeilingEnabled()),
                readDouble(lifecycle, "softAltitudeCeilingY", defaults.softAltitudeCeilingY()),
                readBoolean(lifecycle, "zeroBoundsGuardEnabled", defaults.zeroBoundsGuardEnabled()),
                readBoolean(lifecycle, "stripHardcodedDsync", defaults.stripHardcodedDsync()),
                readBoolean(physicsWatchdog, "enabled", defaults.physicsWatchdogEnabled()),
                readDouble(physicsWatchdog, "alertMs", defaults.physicsAlertMs()),
                readDouble(physicsWatchdog, "protectMs", defaults.physicsProtectMs()),
                readInt(physicsWatchdog, "sustainTicks", defaults.physicsSustainTicks()),
                readDouble(physicsWatchdog, "singleSubstepCapMs", defaults.physicsSingleSubstepCapMs()),
                readBoolean(physicsWatchdog, "autoFreezeSuspects", defaults.physicsAutoFreezeSuspects()),
                readInt(physicsWatchdog, "softFreezeTicks", defaults.physicsSoftFreezeTicks()),
                readInt(physicsWatchdog, "maxStepDivisor", defaults.physicsMaxStepDivisor()),
                readBoolean(physicsWatchdog, "stationaryJamGuardEnabled", defaults.physicsStationaryJamGuardEnabled()),
                readInt(physicsWatchdog, "stationaryJamMinCollisions", defaults.physicsStationaryJamMinCollisions()),
                readInt(physicsWatchdog, "stationaryJamSustainTicks", defaults.physicsStationaryJamSustainTicks()),
                readInt(physicsWatchdog, "stationaryJamSoftFreezeTicks", defaults.physicsStationaryJamSoftFreezeTicks()),
                readBoolean(physicsWatchdog, "unmannedPoweredJamGuardEnabled", defaults.physicsUnmannedPoweredJamGuardEnabled()),
                readInt(physicsWatchdog, "unmannedPoweredJamMinCollisions", defaults.physicsUnmannedPoweredJamMinCollisions()),
                readInt(physicsWatchdog, "unmannedPoweredJamSustainTicks", defaults.physicsUnmannedPoweredJamSustainTicks()),
                readInt(physicsWatchdog, "unmannedPoweredJamSoftFreezeTicks", defaults.physicsUnmannedPoweredJamSoftFreezeTicks()),
                readDouble(physicsWatchdog, "unmannedPoweredJamPlayerRadius", defaults.physicsUnmannedPoweredJamPlayerRadius()),
                readBoolean(chunkLeakGuard, "enabled", defaults.chunkLeakGuardEnabled()),
                readBoolean(aviationGuards, "enabled", defaults.aviationGuardsEnabled()),
                readBoolean(itemIsolation, "enabled", defaults.itemIsolationEnabled()),
                readBoolean(itemIsolation, "skipEntityCollisions", defaults.skipEntityCollisions()),
                readBoolean(itemIsolation, "skipSubLevelBlockCollision", defaults.skipSubLevelBlockCollision()),
                readBoolean(collisionGuard, "enabled", defaults.collisionGuardEnabled()),
                readBoolean(collisionGuard, "guardNonFiniteMotion", defaults.guardNonFiniteMotion()),
                readDouble(collisionGuard, "maxMotionSpeed", defaults.maxMotionSpeed()),
                readBoolean(collisionGuard, "pruneToPlotBounds", defaults.pruneToPlotBounds()),
                readInt(collisionGuard, "maxLocalBlockScanVolume", defaults.maxLocalBlockScanVolume()),
                readBoolean(collisionGuard, "skipPrimedTntSubLevelCollision", defaults.skipPrimedTntSubLevelCollision()),
                readBoolean(optionalGuards, "artOfForgingDragonMistGuard", defaults.artOfForgingDragonMistGuard()),
                readBoolean(optionalGuards, "areaEffectCloudChunkCapEnabled", defaults.areaEffectCloudChunkCapEnabled()),
                readInt(optionalGuards, "maxAreaEffectCloudsPerChunk", defaults.maxAreaEffectCloudsPerChunk()),
                readInt(diagnostics, "maxTrackedWarningKeys", defaults.maxTrackedWarningKeys()),
                readInt(diagnostics, "warnEveryNOccurrences", defaults.warnEveryNOccurrences()),
                readBoolean(diagnostics, "trackBypassCounters", defaults.trackBypassCounters())
        );

        if (dirty) {
            try {
                final Path parent = path.toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
            } catch (final IOException ex) {
                throw new UncheckedIOException(ex);
            }
            format.createWriter().write(root, path, WritingMode.REPLACE_ATOMIC);
        }

        return parsed;
    }

    private static CommentedConfig ensureSection(final CommentedConfig root, final String name, final String comment) {
        final Object existing = root.get(name);
        if (existing instanceof final CommentedConfig section) {
            if (root.getComment(name) == null) {
                root.setComment(name, " " + comment);
            }
            return section;
        }
        final CommentedConfig section = TomlFormat.newConfig(LinkedHashMap::new);
        root.set(name, section);
        root.setComment(name, " " + comment);
        return section;
    }

    private static boolean ensureDefault(final CommentedConfig section, final String key, final Object defaultValue, final String comment) {
        if (section.contains(key)) {
            if (section.getComment(key) == null) {
                section.setComment(key, " " + comment);
                return true;
            }
            return false;
        }
        section.set(key, defaultValue);
        section.setComment(key, " " + comment);
        return true;
    }

    private static boolean readBoolean(final CommentedConfig section, final String key, final boolean fallback) {
        final Object raw = section.get(key);
        if (raw instanceof final Boolean b) {
            return b;
        }
        LOGGER.warn("Expected boolean for config key '{}', got {}; using default {}", key, raw, fallback);
        return fallback;
    }

    private static int readInt(final CommentedConfig section, final String key, final int fallback) {
        final Object raw = section.get(key);
        if (raw instanceof final Number n) {
            final long value = n.longValue();
            return (int) Math.clamp(value, Integer.MIN_VALUE, Integer.MAX_VALUE);
        }
        LOGGER.warn("Expected integer for config key '{}', got {}; using default {}", key, raw, fallback);
        return fallback;
    }

    private static double readDouble(final CommentedConfig section, final String key, final double fallback) {
        final Object raw = section.get(key);
        if (raw instanceof final Number n) {
            final double value = n.doubleValue();
            if (Double.isFinite(value)) {
                return value;
            }
        }
        LOGGER.warn("Expected finite number for config key '{}', got {}; using default {}", key, raw, fallback);
        return fallback;
    }
}
