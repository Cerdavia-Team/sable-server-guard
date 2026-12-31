package dev.cerdavia.sableserverguard.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.cerdavia.sableserverguard.SableGuardMixinPlugin;
import dev.cerdavia.sableserverguard.SableServerGuard;
import dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.config.SableGuardConfig;
import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard;
import dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadPolicy;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.List;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class GuardCommands {
    private GuardCommands() {
    }

    public static void onRegisterCommands(final RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    private static void register(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("sableguard")
                .requires(source -> source.hasPermission(4))
                .then(Commands.literal("status")
                        .executes(ctx -> showStatus(ctx.getSource())))
                .then(Commands.literal("physics")
                        .executes(ctx -> showPhysics(ctx.getSource())))
                .then(Commands.literal("freeze")
                        .then(Commands.argument("uuidPrefix", StringArgumentType.word())
                                .executes(ctx -> setManualFreeze(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "uuidPrefix"),
                                        true
                                ))))
                .then(Commands.literal("unfreeze")
                        .then(Commands.literal("all")
                                .executes(ctx -> unfreezeAll(ctx.getSource())))
                        .then(Commands.argument("uuidPrefix", StringArgumentType.word())
                                .executes(ctx -> setManualFreeze(
                                        ctx.getSource(),
                                        StringArgumentType.getString(ctx, "uuidPrefix"),
                                        false
                                ))))
                .then(Commands.literal("reload")
                        .executes(ctx -> reloadConfig(ctx.getSource())))
                .then(Commands.literal("reset-stats")
                        .executes(ctx -> resetStats(ctx.getSource()))));
    }

    private static int showStatus(final CommandSourceStack source) {
        final SableGuardConfig cfg = ConfigManager.get();
        final GuardDiagnostics.Snapshot snap = GuardDiagnostics.snapshot();

        source.sendSuccess(() -> Component.literal(String.format(
                "[SableServerGuard %s] SableBetterTPS=%s | 配置文件=%s",
                SableServerGuard.version(),
                SableGuardMixinPlugin.isSableBetterTpsDetected() ? "已检测到(自动退让重叠Mixin=" + cfg.yieldToSableBetterTps() + ")" : "未安装",
                ConfigManager.configPath()
        )), false);

        source.sendSuccess(() -> Component.literal(String.format(
                "  模块状态: lifecycle=%s (freezeVoid=%s/%.1f, softCeiling=%s/%.1f, zeroBounds=%s, thrashBackoff=%s, stripDsync=%s) | physicsWatchdog=%s (alert=%.1fms, protect=%.1fms, sustain=%dt, cap=%.1fms, autoFreeze=%s/%dt, maxDiv=1/%dx) | chunkLeakGuard=%s | itemIsolation=%s (entity=%s, subLevelBlock=%s) | collisionGuard=%s (nonFinite=%s, maxSpeed=%.1f, plotPrune=%s, maxVol=%d, skipTnt=%s)",
                cfg.lifecycleEnabled(),
                cfg.freezeVoidSubLevels(),
                cfg.voidFreezeDepthBelowMinY(),
                cfg.softAltitudeCeilingEnabled(),
                cfg.softAltitudeCeilingY(),
                cfg.zeroBoundsGuardEnabled(),
                cfg.holdingThrashBackoffEnabled(),
                cfg.stripHardcodedDsync(),
                cfg.isPhysicsWatchdogActive(),
                cfg.physicsAlertMs(),
                cfg.physicsProtectMs(),
                cfg.physicsSustainTicks(),
                cfg.physicsSingleSubstepCapMs(),
                cfg.physicsAutoFreezeSuspects(),
                cfg.physicsSoftFreezeTicks(),
                cfg.physicsMaxStepDivisor(),
                cfg.chunkLeakGuardEnabled(),
                cfg.itemIsolationEnabled(),
                cfg.skipEntityCollisions(),
                cfg.skipSubLevelBlockCollision(),
                cfg.collisionGuardEnabled(),
                cfg.guardNonFiniteMotion(),
                cfg.maxMotionSpeed(),
                cfg.pruneToPlotBounds(),
                cfg.maxLocalBlockScanVolume(),
                cfg.skipPrimedTntSubLevelCollision()
        )), false);

        source.sendSuccess(() -> Component.literal("  aviationGuards=" + cfg.aviationGuardsEnabled()
                + " | " + AviationCounters.status()), false);

        source.sendSuccess(() -> Component.literal(String.format(
                "  可选非Sable防护(optionalGuards): dragonMist=%s | aecChunkCap=%s (cap=%d)",
                cfg.artOfForgingDragonMistGuard(),
                cfg.areaEffectCloudChunkCapEnabled(),
                cfg.maxAreaEffectCloudsPerChunk()
        )), false);

        source.sendSuccess(() -> Component.literal(String.format(
                "  已应用Mixin(%d): %s",
                SableGuardMixinPlugin.appliedMixins().size(),
                String.join(", ", SableGuardMixinPlugin.appliedMixins())
        )), false);

        if (!SableGuardMixinPlugin.skippedMixins().isEmpty()) {
            source.sendSuccess(() -> Component.literal(String.format(
                    "  已跳过Mixin(%d): %s",
                    SableGuardMixinPlugin.skippedMixins().size(),
                    String.join(", ", SableGuardMixinPlugin.skippedMixins())
            )), false);
        }

        source.sendSuccess(() -> Component.literal(String.format(
                "  生命周期与可选防护计数: 失效方块实体=%d, 重复移除忽略=%d, 旧引用拦截=%d, 孤儿索引清理=%d, 热图分裂中止=%d, 异常槽位隔离=%d, 失效刚体拦截=%d, 虚空子世界冻结=%d, 软限高缓冲=%d, 组装包围盒同步=%d, 零包围盒修复=%d, 误卸载拦截=%d, 抖动退避=%d(跳过=%d), DSYNC剥离=%d, 僵尸皮搋清理=%d, 物理看门狗告警=%d(单子步降档=%d, 步频跳过=%d, 单步截断=%d, 柔和冻结=%d, 停泊穿模冻结=%d, 无人带动力冻结=%d/唤醒=%d, 重入延迟防死锁=%d), 陀螺仪卡死修复=%d, 龙息递归拦截=%d, 药水云超限丢弃=%d | 警告LRU=%d/%d",
                snap.staleBlockEntityStops(),
                snap.idempotentRemovalSkips(),
                snap.staleRemovalRefusals(),
                snap.orphanIndexCleanups(),
                snap.heatmapSplitStops(),
                snap.incompleteRemovalQuarantines(),
                snap.removedBodyGuardTrips(),
                snap.voidSubLevelFreezes(),
                snap.altitudeCeilingClamps(),
                snap.assembledBoundsSyncs(),
                snap.zeroBoundsRepairs(),
                snap.bogusUnloadBlocks(),
                snap.holdingThrashBackoffs(),
                snap.holdingThrashSkips(),
                snap.dsyncStripped(),
                snap.zombiePlungersPruned(),
                snap.physicsWatchdogAlerts(),
                snap.physicsSubstepDrops(),
                snap.physicsStepSkips(),
                snap.physicsSubstepCaps(),
                snap.physicsSoftFreezes(),
                snap.physicsStationaryJamFreezes(),
                snap.physicsUnmannedPoweredJamFreezes(),
                snap.physicsUnmannedPoweredJamWakes(),
                snap.reentrantPhysicsOpsDeferred(),
                snap.gyroscopeStallsPrevented(),
                snap.dragonMistRecursionBlocks(),
                snap.areaEffectCloudCapDrops(),
                snap.trackedWarningKeys(),
                snap.maxTrackedWarningKeys()
        )), false);

        source.sendSuccess(() -> Component.literal(String.format(
                "  碰撞熔断计数: nonFinite=%d, speedLimit=%d, volumeCap=%d | 旁路/裁剪(trackBypassCounters=%s): itemEntity=%d, itemSubLevel=%d, plotPrune=%d, skipTnt=%d, chunkReadGuard=%d, blockChangeSkip=%d",
                snap.collisionNonFiniteTrips(),
                snap.collisionSpeedLimitTrips(),
                snap.collisionVolumeCapTrips(),
                cfg.trackBypassCounters(),
                snap.entityCollisionBypasses(),
                snap.subLevelBlockCollisionBypasses(),
                snap.collisionPlotPrunes(),
                snap.collisionTntBypasses(),
                snap.chunkReadGuardHits(),
                snap.blockChangeFastSkips()
        )), false);

        return 1;
    }

    private static int showPhysics(final CommandSourceStack source) {
        final MinecraftServer server = source.getServer();
        final SableGuardConfig cfg = ConfigManager.get();
        source.sendSuccess(() -> Component.literal(String.format(
                "[SableGuard Physics] 看门狗=%s (alert=%.1fms, protect=%.1fms, sustain=%dt, singleCap=%.1fms, autoFreeze=%s/%dt, maxDiv=1/%dx, stationaryJam=%s[col>=%d,%dt->%dt], unmannedPoweredJam=%s[col>=%d,%dt->%dt,r=%.0fm])",
                cfg.isPhysicsWatchdogActive(),
                cfg.physicsAlertMs(),
                cfg.physicsProtectMs(),
                cfg.physicsSustainTicks(),
                cfg.physicsSingleSubstepCapMs(),
                cfg.physicsAutoFreezeSuspects(),
                cfg.physicsSoftFreezeTicks(),
                cfg.physicsMaxStepDivisor(),
                cfg.isStationaryJamGuardActive(),
                cfg.physicsStationaryJamMinCollisions(),
                cfg.physicsStationaryJamSustainTicks(),
                cfg.physicsStationaryJamSoftFreezeTicks(),
                cfg.isUnmannedPoweredJamGuardActive(),
                cfg.physicsUnmannedPoweredJamMinCollisions(),
                cfg.physicsUnmannedPoweredJamSustainTicks(),
                cfg.physicsUnmannedPoweredJamSoftFreezeTicks(),
                cfg.physicsUnmannedPoweredJamPlayerRadius()
        )), false);

        int printedDims = 0;
        for (final ServerLevel level : server.getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            final PhysicsOverloadGuard.DimensionState state = PhysicsOverloadGuard.getStateIfPresent(level.dimension());
            final List<PhysicsOverloadGuard.RankedSuspect> ranked =
                    PhysicsOverloadGuard.rankSuspects(level, container, state, level.getGameTime());
            if (ranked.isEmpty() && (state == null || state.tracker.totalStepsMeasured() == 0L)) {
                continue;
            }
            printedDims++;
            final PhysicsOverloadPolicy.Tier tier = state != null ? state.tracker.tier() : PhysicsOverloadPolicy.Tier.NORMAL;
            final double ema = state != null ? state.tracker.emaMs() : 0.0D;
            final double normEma = state != null ? state.tracker.normalizedEmaMs() : 0.0D;
            final double last = state != null ? state.tracker.lastStepMs() : 0.0D;
            final double peak = state != null ? state.tracker.peakStepMs() : 0.0D;
            final long skipped = state != null ? state.tracker.totalStepsSkipped() : 0L;
            final long caps = state != null ? state.tracker.totalSubstepCaps() : 0L;
            final int divisor = tier.effectiveDivisor(cfg.physicsMaxStepDivisor());
            source.sendSuccess(() -> Component.literal(String.format(
                    "  [%s] tier=%s (1/%dx) | stepMs: ema=%.2f (norm=%.2f), last=%.2f, peak=%.2f | skipped=%d, caps=%d | loadedSubLevels=%d",
                    level.dimension().location(),
                    tier, divisor, ema, normEma, last, peak, skipped, caps, ranked.size()
            )), false);

            final int limit = Math.min(8, ranked.size());
            for (int i = 0; i < limit; i++) {
                final int rank = i + 1;
                final PhysicsOverloadGuard.RankedSuspect rs = ranked.get(i);
                source.sendSuccess(() -> Component.literal(String.format(
                        "    #%d %s",
                        rank,
                        PhysicsOverloadGuard.formatSuspectShort(rs)
                )), false);
            }
        }
        if (printedDims == 0) {
            source.sendSuccess(() -> Component.literal("  当前所有维度均无已加载物理子世界。"), false);
        }
        return 1;
    }

    private static int setManualFreeze(final CommandSourceStack source, final String uuidPrefixRaw, final boolean freeze) {
        final String prefix = uuidPrefixRaw.toLowerCase(Locale.ROOT);
        final MinecraftServer server = source.getServer();
        int matched = 0;
        for (final ServerLevel level : server.getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            final PhysicsPipeline pipeline = container.physicsSystem() != null ? container.physicsSystem().getPipeline() : null;
            for (final ServerSubLevel sl : container.getAllSubLevels()) {
                if (sl == null || sl.isRemoved() || sl.getUniqueId() == null) {
                    continue;
                }
                if (!sl.getUniqueId().toString().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    continue;
                }
                if (sl instanceof PhysicsFrozenSubLevelAccess pf) {
                    if (freeze) {
                        PhysicsOverloadGuard.zeroVelocityQuietly(pipeline, sl);
                        pf.sableGuard$setManualPhysicsFrozen(true);
                    } else {
                        pf.sableGuard$clearPhysicsFreeze();
                    }
                    matched++;
                    final String idStr = PhysicsOverloadGuard.shortUuid(sl.getUniqueId());
                    final String nameStr = sl.getName() != null && !sl.getName().isBlank() ? "\"" + sl.getName() + "\" " : "";
                    source.sendSuccess(() -> Component.literal(String.format(
                            "[SableGuard] 已%s子世界 %s(%s) @ %s",
                            freeze ? "手动无损柔和冻结" : "解冻",
                            nameStr,
                            idStr,
                            level.dimension().location()
                    )), true);
                }
            }
        }
        if (matched == 0) {
            source.sendFailure(Component.literal("[SableGuard] 未找到 UUID 前缀匹配 '" + uuidPrefixRaw + "' 的已加载子世界（请先用 /sableguard physics 查看）。"));
            return 0;
        }
        return matched;
    }

    private static int unfreezeAll(final CommandSourceStack source) {
        final MinecraftServer server = source.getServer();
        int unfrozen = 0;
        for (final ServerLevel level : server.getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            final long now = level.getGameTime();
            for (final ServerSubLevel sl : container.getAllSubLevels()) {
                if (sl != null && !sl.isRemoved() && sl instanceof PhysicsFrozenSubLevelAccess pf
                        && pf.sableGuard$isPhysicsFrozen(now)) {
                    pf.sableGuard$clearPhysicsFreeze();
                    unfrozen++;
                }
            }
        }
        final int count = unfrozen;
        source.sendSuccess(() -> Component.literal("[SableGuard] 已解冻全部柔和冻结子世界，共 " + count + " 个。"), true);
        return count;
    }

    private static int reloadConfig(final CommandSourceStack source) {
        final SableGuardConfig cfg = ConfigManager.reload();
        source.sendSuccess(() -> Component.literal(String.format(
                "[SableServerGuard] 已重载配置: lifecycle(freezeVoid=%s/%.1f, softCeiling=%s/%.1f, zeroBounds=%s, thrashBackoff=%s) | physicsWatchdog(%s, alert=%.1fms, protect=%.1fms, sustain=%dt, cap=%.1fms, autoFreeze=%s/%dt, maxDiv=1/%dx) | item(entity=%s, subLevel=%s) | collision(nonFinite=%s, maxSpeed=%.1f, plotPrune=%s, maxVol=%d, skipTnt=%s) | optional(dragonMist=%s, aecCap=%s/%d) | trackBypassCounters=%s, maxWarningKeys=%d, warnCadence=%d（注: *.enabled、yieldToSableBetterTps 与 dragonMist 需重启变更 Mixin 加载）",
                cfg.freezeVoidSubLevels(),
                cfg.voidFreezeDepthBelowMinY(),
                cfg.softAltitudeCeilingEnabled(),
                cfg.softAltitudeCeilingY(),
                cfg.zeroBoundsGuardEnabled(),
                cfg.holdingThrashBackoffEnabled(),
                cfg.isPhysicsWatchdogActive(),
                cfg.physicsAlertMs(),
                cfg.physicsProtectMs(),
                cfg.physicsSustainTicks(),
                cfg.physicsSingleSubstepCapMs(),
                cfg.physicsAutoFreezeSuspects(),
                cfg.physicsSoftFreezeTicks(),
                cfg.physicsMaxStepDivisor(),
                cfg.skipEntityCollisions(),
                cfg.skipSubLevelBlockCollision(),
                cfg.guardNonFiniteMotion(),
                cfg.maxMotionSpeed(),
                cfg.pruneToPlotBounds(),
                cfg.maxLocalBlockScanVolume(),
                cfg.skipPrimedTntSubLevelCollision(),
                cfg.artOfForgingDragonMistGuard(),
                cfg.areaEffectCloudChunkCapEnabled(),
                cfg.maxAreaEffectCloudsPerChunk(),
                cfg.trackBypassCounters(),
                cfg.maxTrackedWarningKeys(),
                cfg.warnEveryNOccurrences()
        )), true);
        return 1;
    }

    private static int resetStats(final CommandSourceStack source) {
        GuardDiagnostics.reset();
        for (final PhysicsOverloadGuard.DimensionState state : PhysicsOverloadGuard.allStates().values()) {
            state.tracker.reset();
            state.stationaryJamTracker.reset();
            state.unmannedPoweredJamTracker.reset();
        }
        source.sendSuccess(() -> Component.literal("[SableServerGuard] 已重置统计计数、物理看门狗状态与告警限流缓存。"), true);
        return 1;
    }
}
