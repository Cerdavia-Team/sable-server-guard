package dev.cerdavia.sableserverguard.lifecycle;

import dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.access.RapierPipelineBodyAccess;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.config.SableGuardConfig;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.physics.config.PhysicsConfigData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runtime coordinator for {@link PhysicsOverloadPolicy}:
 * <ul>
 *   <li>Measures {@code SubLevelPhysicsSystem#tickPipelinePhysics} wall-clock duration per dimension.</li>
 *   <li>Collects zero-allocation per-sublevel collision counts/impulses from {@code Rapier3D#clearCollisions}.</li>
 *   <li>Attributes physics overload to specific jammed/thrashing {@link ServerSubLevel}s, emits structured
 *       alerts to logs/OPs/nearby players, and applies progressive non-destructive protection (single-substep
 *       drop, targeted temporary soft-freeze, and bounded step pacing).</li>
 * </ul>
 */
public final class PhysicsOverloadGuard {
    private static final Logger LOGGER = LoggerFactory.getLogger("SableServerGuard");
    private static final long ALERT_COOLDOWN_TICKS = 200L; // 10 seconds
    private static final long OP_ALERT_COOLDOWN_TICKS = 600L; // 30 seconds
    private static final double NEARBY_PLAYER_RADIUS_SQ = 48.0D * 48.0D;

    private static final ConcurrentHashMap<ResourceKey<Level>, DimensionState> DIMENSIONS = new ConcurrentHashMap<>();

    private PhysicsOverloadGuard() {
    }

    public record TickPlan(boolean skipTick, int originalSubsteps, int appliedSubsteps, boolean substepReduced) {
        public static final TickPlan RUN_NORMAL = new TickPlan(false, 1, 1, false);
        public static final TickPlan SKIP = new TickPlan(true, 1, 0, false);

        public TickPlan(final boolean skipTick, final int originalSubsteps, final boolean substepReduced) {
            this(skipTick, originalSubsteps, substepReduced ? 1 : Math.max(1, originalSubsteps), substepReduced);
        }
    }

    public record RankedSuspect(
            ServerSubLevel subLevel,
            PhysicsOverloadPolicy.SuspectInput input,
            double score,
            String nearbyPlayers
    ) {
    }

    public static final class DimensionState {
        public final PhysicsOverloadPolicy.DimensionTracker tracker = new PhysicsOverloadPolicy.DimensionTracker();
        public final PhysicsOverloadPolicy.StationaryJamTracker stationaryJamTracker = new PhysicsOverloadPolicy.StationaryJamTracker();
        public final PhysicsOverloadPolicy.StationaryJamTracker unmannedPoweredJamTracker = new PhysicsOverloadPolicy.StationaryJamTracker();
        int activeUnmannedAutoFrozenCount = 0;
        final Object2IntOpenHashMap<UUID> collisionsByUuid = new Object2IntOpenHashMap<>();
        final Object2DoubleOpenHashMap<UUID> impulseSumByUuid = new Object2DoubleOpenHashMap<>();
        final Object2DoubleOpenHashMap<UUID> maxImpulseByUuid = new Object2DoubleOpenHashMap<>();
        final Object2IntOpenHashMap<UUID> lastCollisionsByUuid = new Object2IntOpenHashMap<>();
        final Object2DoubleOpenHashMap<UUID> lastMaxImpulseByUuid = new Object2DoubleOpenHashMap<>();
        int totalCollisionPairsThisTick = 0;

        void clearTickCollisions() {
            this.lastCollisionsByUuid.clear();
            this.lastCollisionsByUuid.putAll(this.collisionsByUuid);
            this.lastMaxImpulseByUuid.clear();
            this.lastMaxImpulseByUuid.putAll(this.maxImpulseByUuid);
            this.collisionsByUuid.clear();
            this.impulseSumByUuid.clear();
            this.maxImpulseByUuid.clear();
            this.totalCollisionPairsThisTick = 0;
        }
    }

    private static DimensionState stateFor(final ServerLevel level) {
        return DIMENSIONS.computeIfAbsent(level.dimension(), k -> new DimensionState());
    }

    public static DimensionState getStateIfPresent(final ResourceKey<Level> dimension) {
        return dimension != null ? DIMENSIONS.get(dimension) : null;
    }

    public static Map<ResourceKey<Level>, DimensionState> allStates() {
        return DIMENSIONS;
    }

    public static void onLevelUnload(final LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel sl) {
            DIMENSIONS.remove(sl.dimension());
        }
    }

    public static void clearAll() {
        DIMENSIONS.clear();
    }

    /**
     * Zeroes linear & angular velocity on {@code subLevel} without waking its Rapier body when
     * backed by {@code RapierPhysicsPipeline}, allowing soft-frozen bodies to settle into sleep.
     */
    public static void zeroVelocityQuietly(final PhysicsPipeline pipeline, final ServerSubLevel subLevel) {
        if (pipeline == null || subLevel == null || subLevel.isRemoved()) {
            return;
        }
        try {
            if (pipeline instanceof RapierPipelineBodyAccess access) {
                access.sableGuard$zeroVelocityWithoutWakeUp(subLevel);
            } else {
                pipeline.resetVelocity(subLevel);
            }
        } catch (final Throwable ignored) {
            // Body may already be inactive or detached
        }
    }

    /**
     * Called when any block inside a SubLevel's plot changes: immediately clears stationary-jam
     * tracking and unfreezes any automatic (non-manual) physics soft-freeze so player edits,
     * switches, or repairs take effect instantaneously.
     */
    public static void onSubLevelBlockChanged(final ServerLevel level, final ServerSubLevel subLevel) {
        if (subLevel == null) {
            return;
        }
        final UUID uuid = subLevel.getUniqueId();
        if (level != null && uuid != null) {
            final DimensionState state = getStateIfPresent(level.dimension());
            if (state != null) {
                state.stationaryJamTracker.clear(uuid);
                state.unmannedPoweredJamTracker.clear(uuid);
            }
        }
        if (subLevel instanceof PhysicsFrozenSubLevelAccess pf
                && !pf.sableGuard$isManuallyPhysicsFrozen()
                && pf.sableGuard$getAutoPhysicsFrozenUntil() != Long.MIN_VALUE) {
            pf.sableGuard$setAutoPhysicsFrozenUntil(Long.MIN_VALUE);
        }
    }

    public static void onSubLevelRemoved(final ServerLevel level, final SubLevel subLevel) {
        if (level == null || subLevel == null || subLevel.getUniqueId() == null) {
            return;
        }
        final DimensionState state = getStateIfPresent(level.dimension());
        if (state != null) {
            state.stationaryJamTracker.clear(subLevel.getUniqueId());
            state.unmannedPoweredJamTracker.clear(subLevel.getUniqueId());
        }
    }

    /**
     * Called from {@code RapierPhysicsPipelineGuardMixin} right after {@code Rapier3D.clearCollisions(handle)}
     * returns. Reads the already-allocated native collision array (stride 15 doubles) with zero extra JNI calls.
     */
    public static void recordCollisionBatch(
            final ServerLevel level,
            final Int2ObjectMap<ServerSubLevel> activeSubLevels,
            final double[] collisionData
    ) {
        if (level == null || activeSubLevels == null || collisionData == null || collisionData.length < 15) {
            return;
        }
        final SableGuardConfig cfg = ConfigManager.get();
        if (!cfg.isPhysicsWatchdogActive()) {
            return;
        }
        final DimensionState state = stateFor(level);
        final int entries = collisionData.length / 15;
        state.totalCollisionPairsThisTick += entries;
        for (int i = 0; i < entries; i++) {
            final int base = i * 15;
            final int idA = (int) collisionData[base];
            final int idB = (int) collisionData[base + 1];
            final double rawImp = collisionData[base + 2];
            final double impulse = Double.isFinite(rawImp) ? Math.abs(rawImp) : 0.0D;
            final ServerSubLevel slA = activeSubLevels.get(idA);
            if (slA != null && slA.getUniqueId() != null) {
                addBodyCollision(state, slA.getUniqueId(), impulse);
            }
            if (idB != idA) {
                final ServerSubLevel slB = activeSubLevels.get(idB);
                if (slB != null && slB.getUniqueId() != null) {
                    addBodyCollision(state, slB.getUniqueId(), impulse);
                }
            }
        }
    }

    /** Direct UUID-keyed collision telemetry helper (used by tests and non-Rapier pipelines). */
    public static void recordSubLevelCollision(final ServerLevel level, final UUID subLevelUuid, final double impulse) {
        if (level == null || subLevelUuid == null || !ConfigManager.get().isPhysicsWatchdogActive()) {
            return;
        }
        final DimensionState state = stateFor(level);
        state.totalCollisionPairsThisTick++;
        addBodyCollision(state, subLevelUuid, Double.isFinite(impulse) ? Math.abs(impulse) : 0.0D);
    }

    private static void addBodyCollision(final DimensionState state, final UUID uuid, final double impulse) {
        state.collisionsByUuid.addTo(uuid, 1);
        state.impulseSumByUuid.addTo(uuid, impulse);
        final double prevMax = state.maxImpulseByUuid.getDouble(uuid);
        if (impulse > prevMax) {
            state.maxImpulseByUuid.put(uuid, impulse);
        }
    }

    public static TickPlan beforePhysicsTick(
            final ServerLevel level,
            final PhysicsConfigData config
    ) {
        if (level == null) {
            return TickPlan.RUN_NORMAL;
        }
        final SableGuardConfig cfg = ConfigManager.get();
        if (!cfg.isPhysicsWatchdogActive()) {
            return TickPlan.RUN_NORMAL;
        }
        final DimensionState state = stateFor(level);
        if (state.tracker.shouldSkipThisTick(cfg.physicsMaxStepDivisor())) {
            GuardDiagnostics.recordPhysicsStepSkip();
            return TickPlan.SKIP;
        }
        final int orig = config != null ? Math.max(1, config.substepsPerTick) : 1;
        if (config != null && config.substepsPerTick > 1) {
            final int targetSubsteps = state.tracker.effectiveSubsteps(config.substepsPerTick);
            if (targetSubsteps < config.substepsPerTick) {
                config.substepsPerTick = targetSubsteps;
                GuardDiagnostics.recordPhysicsSubstepDrop();
                return new TickPlan(false, orig, targetSubsteps, true);
            }
        }
        return orig == 1 ? TickPlan.RUN_NORMAL : new TickPlan(false, orig, orig, false);
    }

    public static boolean shouldCapRemainingSubsteps(final ServerLevel level, final double substepElapsedMs) {
        final SableGuardConfig cfg = ConfigManager.get();
        if (!cfg.isPhysicsWatchdogActive()) {
            return false;
        }
        if (substepElapsedMs >= cfg.physicsSingleSubstepCapMs()) {
            if (level != null) {
                stateFor(level).tracker.recordSubstepCap();
            }
            GuardDiagnostics.recordPhysicsSubstepCap();
            return true;
        }
        return false;
    }

    public static void afterPhysicsTick(
            final ServerLevel level,
            final ServerSubLevelContainer container,
            final PhysicsPipeline pipeline,
            final double totalElapsedMs
    ) {
        afterPhysicsTick(level, container, pipeline, totalElapsedMs, 1, 1);
    }

    public static void afterPhysicsTick(
            final ServerLevel level,
            final ServerSubLevelContainer container,
            final PhysicsPipeline pipeline,
            final double totalElapsedMs,
            final int configuredSubsteps,
            final int appliedSubsteps
    ) {
        if (level == null) {
            return;
        }
        final SableGuardConfig cfg = ConfigManager.get();
        if (!cfg.isPhysicsWatchdogActive()) {
            return;
        }
        final DimensionState state = stateFor(level);
        try {
            final PhysicsOverloadPolicy.StepDecision decision = state.tracker.recordMeasuredStep(
                    totalElapsedMs,
                    configuredSubsteps,
                    appliedSubsteps,
                    cfg.physicsAlertMs(),
                    cfg.physicsProtectMs(),
                    cfg.physicsSustainTicks(),
                    cfg.physicsMaxStepDivisor()
            );

            final long gameTime = level.getGameTime();
            final boolean escalated = decision.escalated();
            final boolean recovered = decision.recovered();

            if ((cfg.isStationaryJamGuardActive() || cfg.isUnmannedPoweredJamGuardActive()) && container != null) {
                evaluateStationaryJamSubLevels(level, container, pipeline, state, cfg, gameTime);
            }

            if (recovered && decision.currentTier() == PhysicsOverloadPolicy.Tier.NORMAL) {
                LOGGER.info(
                        "[PhysicsWatchdog] Dimension {} physics recovered to NORMAL (ema={}ms, normEma={}ms, last={}ms)",
                        level.dimension().location(),
                        fmt1(decision.emaMs()),
                        fmt1(state.tracker.normalizedEmaMs()),
                        fmt1(totalElapsedMs)
                );
                return;
            }

            if (decision.shouldAlert() || decision.shouldAutoFreeze()) {
                final boolean emitAlert = state.tracker.shouldEmitWatchdogAlert(
                        gameTime,
                        decision.currentTier(),
                        escalated,
                        ALERT_COOLDOWN_TICKS
                );
                final boolean notifyOps = state.tracker.shouldNotifyOps(
                        gameTime,
                        decision.currentTier(),
                        escalated,
                        OP_ALERT_COOLDOWN_TICKS
                );
                final boolean tryAutoFreeze;
                if (cfg.physicsAutoFreezeSuspects() && decision.shouldAutoFreeze()) {
                    if (escalated && decision.currentTier().level() >= PhysicsOverloadPolicy.Tier.PROTECT_HALF.level()) {
                        state.tracker.markAutoFreezeTriggered(gameTime);
                        tryAutoFreeze = true;
                    } else {
                        tryAutoFreeze = state.tracker.canTriggerAutoFreeze(gameTime, cfg.physicsSoftFreezeTicks());
                    }
                } else {
                    tryAutoFreeze = false;
                }

                if (emitAlert || notifyOps || tryAutoFreeze) {
                    final List<RankedSuspect> ranked = rankSuspects(level, container, state, gameTime);
                    if (emitAlert || notifyOps) {
                        GuardDiagnostics.recordPhysicsWatchdogAlert();
                        emitWatchdogAlert(level, state, decision, cfg, ranked, notifyOps);
                    }
                    if (tryAutoFreeze && !ranked.isEmpty()) {
                        applyAutoSoftFreeze(level, pipeline, decision, cfg, ranked, gameTime);
                    }
                }
            }
        } finally {
            state.clearTickCollisions();
        }
    }

    public static List<RankedSuspect> rankSuspects(
            final ServerLevel level,
            final ServerSubLevelContainer container,
            final DimensionState state,
            final long gameTime
    ) {
        final List<RankedSuspect> result = new ArrayList<>();
        if (container == null) {
            return result;
        }
        final List<ServerSubLevel> all = new ArrayList<>();
        for (final ServerSubLevel sl : container.getAllSubLevels()) {
            if (sl != null && !sl.isRemoved()) {
                all.add(sl);
            }
        }
        final int n = all.size();
        final boolean[] overlaps = new boolean[n];
        for (int i = 0; i < n; i++) {
            final BoundingBox3dc a = all.get(i).boundingBox();
            if (a == null) {
                continue;
            }
            for (int j = i + 1; j < n; j++) {
                final BoundingBox3dc b = all.get(j).boundingBox();
                if (b != null && boxesOverlap(a, b)) {
                    overlaps[i] = true;
                    overlaps[j] = true;
                }
            }
        }

        for (int i = 0; i < n; i++) {
            final ServerSubLevel sl = all.get(i);
            final UUID uuid = sl.getUniqueId();
            int cols = 0;
            double impSum = 0.0D;
            double maxImp = 0.0D;
            if (state != null && uuid != null) {
                cols = state.collisionsByUuid.getInt(uuid);
                if (cols == 0) {
                    cols = state.lastCollisionsByUuid.getInt(uuid);
                }
                impSum = state.impulseSumByUuid.getDouble(uuid);
                maxImp = state.maxImpulseByUuid.getDouble(uuid);
                if (maxImp == 0.0D) {
                    maxImp = state.lastMaxImpulseByUuid.getDouble(uuid);
                }
            }

            final double linSpeed = sl.latestLinearVelocity != null ? sl.latestLinearVelocity.length() : 0.0D;
            final double angSpeed = sl.latestAngularVelocity != null ? sl.latestAngularVelocity.length() : 0.0D;
            final int forceGroups = sl.getQueuedForceGroups() != null ? sl.getQueuedForceGroups().size() : 0;
            final BoundingBox3dc gb = sl.boundingBox();
            final double cx = gb != null ? 0.5D * (gb.minX() + gb.maxX()) : sl.logicalPose().position().x();
            final double cy = gb != null ? 0.5D * (gb.minY() + gb.maxY()) : sl.logicalPose().position().y();
            final double cz = gb != null ? 0.5D * (gb.minZ() + gb.maxZ()) : sl.logicalPose().position().z();

            long vol = 1L;
            final BoundingBox3ic plotBox = sl.getPlot() != null ? sl.getPlot().getBoundingBox() : null;
            if (plotBox != null
                    && plotBox.maxX() >= plotBox.minX()
                    && plotBox.maxY() >= plotBox.minY()
                    && plotBox.maxZ() >= plotBox.minZ()) {
                final long dx = Math.max(1L, (long) plotBox.maxX() - plotBox.minX() + 1L);
                final long dy = Math.max(1L, (long) plotBox.maxY() - plotBox.minY() + 1L);
                final long dz = Math.max(1L, (long) plotBox.maxZ() - plotBox.minZ() + 1L);
                vol = dx * dy * dz;
            }

            final boolean frozen = sl instanceof PhysicsFrozenSubLevelAccess pf && pf.sableGuard$isPhysicsFrozen(gameTime);
            final PhysicsOverloadPolicy.SuspectInput input = new PhysicsOverloadPolicy.SuspectInput(
                    sl.getUniqueId(),
                    sl.getName(),
                    cx, cy, cz,
                    linSpeed, angSpeed,
                    cols, maxImp, impSum,
                    forceGroups,
                    overlaps[i],
                    vol,
                    frozen
            );
            final double score = PhysicsOverloadPolicy.scoreSuspect(input);
            result.add(new RankedSuspect(sl, input, score, findNearbyPlayerNames(level, cx, cy, cz)));
        }

        result.sort(Comparator.comparingDouble(RankedSuspect::score).reversed());
        return result;
    }

    private static void emitWatchdogAlert(
            final ServerLevel level,
            final DimensionState state,
            final PhysicsOverloadPolicy.StepDecision decision,
            final SableGuardConfig cfg,
            final List<RankedSuspect> ranked,
            final boolean notifyOps
    ) {
        final int divisor = decision.currentTier().effectiveDivisor(cfg.physicsMaxStepDivisor());
        final StringBuilder sb = new StringBuilder();
        final int limit = Math.min(3, ranked.size());
        for (int i = 0; i < limit; i++) {
            final RankedSuspect rs = ranked.get(i);
            if (i > 0) {
                sb.append("; ");
            }
            sb.append(formatSuspectShort(rs));
        }
        LOGGER.warn(
                "[PhysicsWatchdog] {} tier={}->{}, ema={}ms, normEma={}ms, last={}ms, divisor=1/{}x, subLevels={}, colPairs={}, suspects=[{}]",
                level.dimension().location(),
                decision.previousTier(),
                decision.currentTier(),
                fmt1(decision.emaMs()),
                fmt1(state.tracker.normalizedEmaMs()),
                fmt1(state.tracker.lastStepMs()),
                divisor,
                ranked.size(),
                state.totalCollisionPairsThisTick,
                sb
        );

        // Notify nearby players of top suspect on Tier 1+
        if (!ranked.isEmpty() && ranked.get(0).score() >= PhysicsOverloadPolicy.MIN_AUTO_FREEZE_SCORE) {
            final RankedSuspect top = ranked.get(0);
            final Component msg = Component.literal(String.format(
                    "§e[物理监控] 附近物理结构 %s 耗时异常 (%s ms/t, 档位=%s)，已启用防卡保护，请检查是否发生卡嵌或过载",
                    displayName(top.input()),
                    fmt1(decision.emaMs()),
                    decision.currentTier()
            ));
            notifyNearbyPlayers(level, top.input().x(), top.input().y(), top.input().z(), msg, true);
        }

        // Notify online OPs on rate-limited tier escalation (higher tiers pass immediately)
        if (notifyOps) {
            final MinecraftServer server = level.getServer();
            if (server != null) {
                final Component opMsg = Component.literal(String.format(
                        "§6[SableGuard] 物理耗时告警: %s 档位=%s (ema=%sms, 1/%dx) | 嫌疑结构: %s（可用 /sableguard physics 查看）",
                        level.dimension().location(),
                        decision.currentTier(),
                        fmt1(decision.emaMs()),
                        divisor,
                        limit > 0 ? formatSuspectShort(ranked.get(0)) : "无"
                ));
                for (final ServerPlayer player : server.getPlayerList().getPlayers()) {
                    if (player.hasPermissions(2)) {
                        player.sendSystemMessage(opMsg);
                    }
                }
            }
        }
    }

    private static void evaluateStationaryJamSubLevels(
            final ServerLevel level,
            final ServerSubLevelContainer container,
            final PhysicsPipeline pipeline,
            final DimensionState state,
            final SableGuardConfig cfg,
            final long gameTime
    ) {
        final boolean stationaryActive = cfg.isStationaryJamGuardActive();
        final boolean unmannedActive = cfg.isUnmannedPoweredJamGuardActive();
        if (state.collisionsByUuid.isEmpty()
                && !state.stationaryJamTracker.hasAnyActiveStreak()
                && !state.unmannedPoweredJamTracker.hasAnyActiveStreak()
                && state.activeUnmannedAutoFrozenCount <= 0) {
            return;
        }
        final List<ServerSubLevel> subLevels = container.getAllSubLevels();
        if (subLevels.isEmpty()) {
            state.stationaryJamTracker.reset();
            state.unmannedPoweredJamTracker.reset();
            state.activeUnmannedAutoFrozenCount = 0;
            return;
        }
        final int minCols = cfg.physicsStationaryJamMinCollisions();
        final int sustainTicks = cfg.physicsStationaryJamSustainTicks();
        final int freezeTicks = cfg.physicsStationaryJamSoftFreezeTicks();
        final int unmannedMinCols = cfg.physicsUnmannedPoweredJamMinCollisions();
        final int unmannedSustainTicks = cfg.physicsUnmannedPoweredJamSustainTicks();
        final int unmannedFreezeTicks = cfg.physicsUnmannedPoweredJamSoftFreezeTicks();
        final double playerRadius = cfg.physicsUnmannedPoweredJamPlayerRadius();
        final double playerRadiusSq = playerRadius * playerRadius;
        final boolean needLiveIds = state.stationaryJamTracker.hasAnyActiveStreak()
                || state.unmannedPoweredJamTracker.hasAnyActiveStreak();
        final Set<UUID> liveIds = needLiveIds ? new HashSet<>(subLevels.size()) : null;
        int unmannedFrozenNow = 0;

        for (int i = 0; i < subLevels.size(); i++) {
            final ServerSubLevel sl = subLevels.get(i);
            if (sl == null || sl.isRemoved()) {
                continue;
            }
            final UUID uuid = sl.getUniqueId();
            if (uuid == null) {
                continue;
            }
            if (liveIds != null) {
                liveIds.add(uuid);
            }
            final PhysicsFrozenSubLevelAccess pf = sl instanceof PhysicsFrozenSubLevelAccess access ? access : null;
            boolean alreadyFrozen = pf != null && pf.sableGuard$isPhysicsFrozen(gameTime);

            // Immediately unfreeze unmanned-powered soft-frozen ships the instant any player approaches.
            if (pf != null && pf.sableGuard$isUnmannedPoweredAutoFrozen()) {
                if (!alreadyFrozen || pf.sableGuard$isManuallyPhysicsFrozen()) {
                    pf.sableGuard$setUnmannedPoweredAutoFrozen(false);
                } else {
                    final BoundingBox3dc gbWake = sl.boundingBox();
                    final double wx = gbWake != null ? 0.5D * (gbWake.minX() + gbWake.maxX()) : sl.logicalPose().position().x();
                    final double wy = gbWake != null ? 0.5D * (gbWake.minY() + gbWake.maxY()) : sl.logicalPose().position().y();
                    final double wz = gbWake != null ? 0.5D * (gbWake.minZ() + gbWake.maxZ()) : sl.logicalPose().position().z();
                    if (hasNearbyPlayer(level, wx, wy, wz, playerRadiusSq)) {
                        pf.sableGuard$setAutoPhysicsFrozenUntil(Long.MIN_VALUE);
                        pf.sableGuard$setUnmannedPoweredAutoFrozen(false);
                        state.unmannedPoweredJamTracker.clear(uuid);
                        GuardDiagnostics.recordPhysicsUnmannedPoweredJamWake();
                        alreadyFrozen = false;
                    } else {
                        unmannedFrozenNow++;
                    }
                }
            }

            final int cols = state.collisionsByUuid.getInt(uuid);
            final double linSpeed = sl.latestLinearVelocity != null ? sl.latestLinearVelocity.length() : 0.0D;
            final double angSpeed = sl.latestAngularVelocity != null ? sl.latestAngularVelocity.length() : 0.0D;
            final int forceGroups = sl.getQueuedForceGroups() != null ? sl.getQueuedForceGroups().size() : 0;

            boolean frozeThisTick = false;
            if (stationaryActive) {
                final boolean isJamming = PhysicsOverloadPolicy.isStationaryJamSample(
                        linSpeed,
                        angSpeed,
                        forceGroups,
                        cols,
                        minCols,
                        alreadyFrozen
                );
                if (state.stationaryJamTracker.recordSample(uuid, isJamming, sustainTicks) && pf != null) {
                    // Zero velocity quietly BEFORE setting the frozen flag so the call is not blocked by our own guard
                    // and uses wakeUp=false so Rapier can immediately settle the jammed body to sleep.
                    zeroVelocityQuietly(pipeline, sl);
                    final long untilTick = gameTime + freezeTicks;
                    pf.sableGuard$setAutoPhysicsFrozenUntil(untilTick);
                    pf.sableGuard$setUnmannedPoweredAutoFrozen(false);
                    GuardDiagnostics.recordPhysicsStationaryJamFreeze();
                    GuardDiagnostics.recordPhysicsSoftFreeze();
                    alreadyFrozen = true;
                    frozeThisTick = true;

                    final BoundingBox3dc gb = sl.boundingBox();
                    final double cx = gb != null ? 0.5D * (gb.minX() + gb.maxX()) : sl.logicalPose().position().x();
                    final double cy = gb != null ? 0.5D * (gb.minY() + gb.maxY()) : sl.logicalPose().position().y();
                    final double cz = gb != null ? 0.5D * (gb.minZ() + gb.maxZ()) : sl.logicalPose().position().z();
                    final String name = (sl.getName() != null && !sl.getName().isBlank())
                            ? "\"" + sl.getName() + "\"(" + shortUuid(uuid) + ")"
                            : shortUuid(uuid);
                    GuardDiagnostics.warnLimited(
                            "stationary-jam-freeze:" + uuid,
                            "[PhysicsWatchdog] Soft-froze stationary colliding sub-level {}@(%.0f,%.0f,%.0f) for {} ticks (col={}, sustain={}t, players={})"
                                    .replace("(%.0f,%.0f,%.0f)", String.format(java.util.Locale.ROOT, "(%.0f,%.0f,%.0f)", cx, cy, cz)),
                            name,
                            freezeTicks,
                            cols,
                            sustainTicks,
                            findNearbyPlayerNames(level, cx, cy, cz)
                    );
                    final Component playerMsg = Component.literal(String.format(
                            "§e[物理保护] 停泊结构 %s 持续穿模碰撞 (col=%d)，已自动无损柔和冻结 %.0f 秒（改船/拆修会立刻解冻）",
                            name,
                            cols,
                            freezeTicks / 20.0D
                    ));
                    notifyNearbyPlayers(level, cx, cy, cz, playerMsg, true);
                }
            }

            if (unmannedActive && !frozeThisTick) {
                boolean isUnmannedJam = false;
                if (!alreadyFrozen
                        && forceGroups > 0
                        && cols >= unmannedMinCols
                        && linSpeed < PhysicsOverloadPolicy.STATIONARY_JAM_MAX_LINEAR_SPEED
                        && angSpeed < PhysicsOverloadPolicy.STATIONARY_JAM_MAX_ANGULAR_SPEED) {
                    final BoundingBox3dc gb = sl.boundingBox();
                    final double cx = gb != null ? 0.5D * (gb.minX() + gb.maxX()) : sl.logicalPose().position().x();
                    final double cy = gb != null ? 0.5D * (gb.minY() + gb.maxY()) : sl.logicalPose().position().y();
                    final double cz = gb != null ? 0.5D * (gb.minZ() + gb.maxZ()) : sl.logicalPose().position().z();
                    final boolean nearby = hasNearbyPlayer(level, cx, cy, cz, playerRadiusSq);
                    isUnmannedJam = PhysicsOverloadPolicy.isUnmannedPoweredJamSample(
                            linSpeed,
                            angSpeed,
                            forceGroups,
                            cols,
                            unmannedMinCols,
                            nearby,
                            false
                    );
                }
                if (state.unmannedPoweredJamTracker.recordSample(uuid, isUnmannedJam, unmannedSustainTicks) && pf != null) {
                    zeroVelocityQuietly(pipeline, sl);
                    final long untilTick = gameTime + unmannedFreezeTicks;
                    pf.sableGuard$setAutoPhysicsFrozenUntil(untilTick);
                    pf.sableGuard$setUnmannedPoweredAutoFrozen(true);
                    unmannedFrozenNow++;
                    GuardDiagnostics.recordPhysicsUnmannedPoweredJamFreeze();
                    GuardDiagnostics.recordPhysicsSoftFreeze();

                    final BoundingBox3dc gb = sl.boundingBox();
                    final double cx = gb != null ? 0.5D * (gb.minX() + gb.maxX()) : sl.logicalPose().position().x();
                    final double cy = gb != null ? 0.5D * (gb.minY() + gb.maxY()) : sl.logicalPose().position().y();
                    final double cz = gb != null ? 0.5D * (gb.minZ() + gb.maxZ()) : sl.logicalPose().position().z();
                    final String name = (sl.getName() != null && !sl.getName().isBlank())
                            ? "\"" + sl.getName() + "\"(" + shortUuid(uuid) + ")"
                            : shortUuid(uuid);
                    GuardDiagnostics.warnLimited(
                            "unmanned-powered-jam-freeze:" + uuid,
                            "[PhysicsWatchdog] Soft-froze unmanned powered jammed sub-level {}@(%.0f,%.0f,%.0f) for {} ticks (col={}, fg={}, sustain={}t, playerRadius=%.0fm)"
                                    .replace("(%.0f,%.0f,%.0f)", String.format(java.util.Locale.ROOT, "(%.0f,%.0f,%.0f)", cx, cy, cz))
                                    .replace("playerRadius=%.0fm", String.format(java.util.Locale.ROOT, "playerRadius=%.0fm", playerRadius)),
                            name,
                            unmannedFreezeTicks,
                            cols,
                            forceGroups,
                            unmannedSustainTicks
                    );
                }
            }
        }

        state.activeUnmannedAutoFrozenCount = unmannedFrozenNow;
        if (liveIds != null) {
            state.stationaryJamTracker.retainOnly(liveIds);
            state.unmannedPoweredJamTracker.retainOnly(liveIds);
        }
    }

    private static void applyAutoSoftFreeze(
            final ServerLevel level,
            final PhysicsPipeline pipeline,
            final PhysicsOverloadPolicy.StepDecision decision,
            final SableGuardConfig cfg,
            final List<RankedSuspect> ranked,
            final long gameTime
    ) {
        final long untilTick = gameTime + cfg.physicsSoftFreezeTicks();
        final double durationSec = cfg.physicsSoftFreezeTicks() / 20.0D;
        int frozenNow = 0;
        for (int i = 0; i < ranked.size() && frozenNow < 2; i++) {
            final RankedSuspect rs = ranked.get(i);
            if (rs.score() < PhysicsOverloadPolicy.MIN_AUTO_FREEZE_SCORE) {
                break;
            }
            // Freeze top #1 suspect; only also freeze #2 if overlapping or also high-collision
            if (frozenNow > 0 && !rs.input().overlappingOtherSubLevel() && rs.input().collisionCount() < 2) {
                break;
            }
            if (!(rs.subLevel() instanceof PhysicsFrozenSubLevelAccess pf)) {
                continue;
            }
            if (pf.sableGuard$isPhysicsFrozen(gameTime)) {
                // Extend active auto-freeze while still overloaded
                if (!pf.sableGuard$isManuallyPhysicsFrozen()) {
                    pf.sableGuard$setAutoPhysicsFrozenUntil(untilTick);
                }
                continue;
            }
            // Zero velocity quietly BEFORE setting the frozen flag so the call is not self-canceled
            // and uses wakeUp=false to let Rapier settle the body into sleep.
            zeroVelocityQuietly(pipeline, rs.subLevel());
            pf.sableGuard$setAutoPhysicsFrozenUntil(untilTick);
            GuardDiagnostics.recordPhysicsSoftFreeze();
            frozenNow++;
            LOGGER.warn(
                    "[PhysicsWatchdog] Non-destructively soft-froze suspect sub-level {} for {} ticks (untilTick={}, ema={}ms, score={})",
                    formatSuspectShort(rs),
                    cfg.physicsSoftFreezeTicks(),
                    untilTick,
                    fmt1(decision.emaMs()),
                    fmt1(rs.score())
            );
            final Component playerMsg = Component.literal(String.format(
                    "§c[物理保护] 物理结构 %s 持续卡嵌高耗 (%s ms/t)，已无损柔和冻结 %.0f 秒防拖垮全服（不会删船，可直接拆修或等自动恢复）",
                    displayName(rs.input()),
                    fmt1(decision.emaMs()),
                    durationSec
            ));
            notifyNearbyPlayers(level, rs.input().x(), rs.input().y(), rs.input().z(), playerMsg, false);
        }
    }

    private static boolean boxesOverlap(final BoundingBox3dc a, final BoundingBox3dc b) {
        return a.minX() <= b.maxX() && a.maxX() >= b.minX()
                && a.minY() <= b.maxY() && a.maxY() >= b.minY()
                && a.minZ() <= b.maxZ() && a.maxZ() >= b.minZ();
    }

    private static boolean hasNearbyPlayer(
            final ServerLevel level,
            final double x,
            final double y,
            final double z,
            final double radiusSq
    ) {
        final List<ServerPlayer> players = level.players();
        for (int i = 0; i < players.size(); i++) {
            final Vec3 p = players.get(i).position();
            final double dx = p.x - x;
            final double dy = p.y - y;
            final double dz = p.z - z;
            if (dx * dx + dy * dy + dz * dz <= radiusSq) {
                return true;
            }
        }
        return false;
    }

    private static String findNearbyPlayerNames(final ServerLevel level, final double x, final double y, final double z) {
        final StringBuilder sb = new StringBuilder();
        for (final ServerPlayer player : level.players()) {
            final Vec3 p = player.position();
            final double dx = p.x - x;
            final double dy = p.y - y;
            final double dz = p.z - z;
            if (dx * dx + dy * dy + dz * dz <= NEARBY_PLAYER_RADIUS_SQ) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(player.getGameProfile().getName());
            }
        }
        return sb.length() > 0 ? sb.toString() : "-";
    }

    private static void notifyNearbyPlayers(
            final ServerLevel level,
            final double x,
            final double y,
            final double z,
            final Component message,
            final boolean actionBar
    ) {
        for (final ServerPlayer player : level.players()) {
            final Vec3 p = player.position();
            final double dx = p.x - x;
            final double dy = p.y - y;
            final double dz = p.z - z;
            if (dx * dx + dy * dy + dz * dz <= NEARBY_PLAYER_RADIUS_SQ) {
                player.displayClientMessage(message, actionBar);
            }
        }
    }

    public static String displayName(final PhysicsOverloadPolicy.SuspectInput in) {
        final String shortId = shortUuid(in.uuid());
        if (in.name() != null && !in.name().isBlank()) {
            return "\"" + in.name() + "\"(" + shortId + ")";
        }
        return shortId;
    }

    public static String shortUuid(final UUID uuid) {
        if (uuid == null) {
            return "null";
        }
        final String s = uuid.toString();
        return s.length() >= 8 ? s.substring(0, 8) : s;
    }

    public static String formatSuspectShort(final RankedSuspect rs) {
        final PhysicsOverloadPolicy.SuspectInput in = rs.input();
        return String.format(
                "%s@(%.0f,%.0f,%.0f) score=%.1f v=%.2f w=%.2f col=%d imp=%.1f ov=%s fg=%d players=%s%s",
                displayName(in),
                in.x(), in.y(), in.z(),
                rs.score(),
                in.linearSpeed(),
                in.angularSpeed(),
                in.collisionCount(),
                in.maxImpulse(),
                in.overlappingOtherSubLevel() ? "Y" : "N",
                in.activeForceGroups(),
                rs.nearbyPlayers(),
                in.alreadyFrozen() ? " [FROZEN]" : ""
        );
    }

    public static String fmt1(final double value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }
}
