package dev.cerdavia.sableserverguard.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cerdavia.sableserverguard.access.PhysicsChunkTicketManagerAccess;
import dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.access.VoidFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.BlockChangePhysicsFilter;
import dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard;
import dev.cerdavia.sableserverguard.lifecycle.PhysicsSubstepTracker;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.object.ArbitraryPhysicsObject;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.physics.config.PhysicsConfigData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import java.util.Collection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards {@link SubLevelPhysicsSystem} pose/mass callbacks against already-removed sub-levels,
 * clears soft-freeze state on removal, and runs the real-time {@link PhysicsOverloadGuard}
 * watchdog (wall-clock timing, dynamic single-substep drop, same-tick substep cap, suspect
 * soft-freezing, and bounded pacing) around {@code tickPipelinePhysics}.
 */
@Mixin(value = SubLevelPhysicsSystem.class, priority = 1050, remap = false)
public abstract class SubLevelPhysicsSystemGuardMixin {
    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Final
    private PhysicsConfigData config;

    @Shadow
    @Final
    private PhysicsPipeline pipeline;

    @Shadow
    @Final
    private PhysicsChunkTicketManager ticketManager;

    @Shadow
    @Final
    private Collection<ArbitraryPhysicsObject> arbitraryObjects;

    @Shadow
    private int currentSubstep;

    @Shadow
    public abstract void wakeUpObjectsAt(int x, int y, int z);

    @WrapOperation(
            method = "tick(Ldev/ryanhcode/sable/api/sublevel/SubLevelContainer;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem;tickPipelinePhysics(Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;)V"
            ),
            require = 1
    )
    private void sableGuard$governPhysicsStepBudget(
            final SubLevelPhysicsSystem instance,
            final ServerSubLevelContainer container,
            final Operation<Void> original
    ) {
        final PhysicsOverloadGuard.TickPlan plan = PhysicsOverloadGuard.beforePhysicsTick(this.level, this.config);
        if (plan.skipTick()) {
            return;
        }
        final long startNs = System.nanoTime();
        try {
            original.call(instance, container);
        } finally {
            if (plan.substepReduced() && this.config != null && plan.originalSubsteps() > 0) {
                this.config.substepsPerTick = plan.originalSubsteps();
            }
        }
        final double elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0D;
        PhysicsOverloadGuard.afterPhysicsTick(
                this.level,
                container,
                this.pipeline,
                elapsedMs,
                plan.originalSubsteps(),
                plan.appliedSubsteps()
        );
    }

    @Inject(
            method = "tickPipelinePhysics(Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;)V",
            at = @At("HEAD"),
            require = 1
    )
    private void sableGuard$markNewPhysicsTickSequence(
            final ServerSubLevelContainer container,
            final CallbackInfo ci
    ) {
        PhysicsSubstepTracker.beginPhysicsTick();
    }

    @WrapOperation(
            method = "tickPipelinePhysics(Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;physicsTick(D)V"
            ),
            require = 1
    )
    private void sableGuard$capSingleOverrunSubstep(
            final PhysicsPipeline pipe,
            final double dt,
            final Operation<Void> original
    ) {
        final boolean hasMoreSubsteps = this.config != null
                && this.config.substepsPerTick > 1
                && (this.currentSubstep + 1) < this.config.substepsPerTick
                && ConfigManager.get().isPhysicsWatchdogActive();
        if (!hasMoreSubsteps) {
            original.call(pipe, dt);
            return;
        }
        final long subStartNs = System.nanoTime();
        original.call(pipe, dt);
        final double subMs = (System.nanoTime() - subStartNs) / 1_000_000.0D;
        if (PhysicsOverloadGuard.shouldCapRemainingSubsteps(this.level, subMs)) {
            this.currentSubstep = this.config.substepsPerTick;
        }
    }

    @Inject(method = "updatePose", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$skipRemovedUpdatePose(final ServerSubLevel subLevel, final CallbackInfo ci) {
        if (subLevel == null || subLevel.isRemoved()) {
            ci.cancel();
        }
    }

    @Inject(method = "onSubLevelRemoved", at = @At("HEAD"), require = 1)
    private void sableGuard$clearVoidFrozenOnRemove(
            final SubLevel subLevel,
            final SubLevelRemovalReason reason,
            final CallbackInfo ci
    ) {
        if (subLevel instanceof VoidFrozenSubLevelAccess vf && vf.sableGuard$isVoidFrozen()) {
            vf.sableGuard$setVoidFrozen(false);
        }
        if (subLevel instanceof PhysicsFrozenSubLevelAccess pf) {
            pf.sableGuard$clearPhysicsFreeze();
        }
        PhysicsOverloadGuard.onSubLevelRemoved(this.level, subLevel);
    }

    @Inject(
            method = "handleBlockChange(Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/chunk/LevelChunkSection;IIILnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$fastSkipUntrackedOrNoOpBlockChange(
            final SectionPos sectionPos,
            final LevelChunkSection section,
            final int localX,
            final int localY,
            final int localZ,
            final BlockState oldState,
            final BlockState newState,
            final CallbackInfo ci
    ) {
        if (sectionPos == null || this.level == null) {
            return;
        }
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(this.level);
        final boolean isPlot = container != null && container.inBounds(sectionPos.x(), sectionPos.z());
        if (isPlot) {
            // Immediately release any automatic stationary-jam / watchdog soft-freeze when a plot block changes.
            final LevelPlot plot = container.getPlot(sectionPos.x(), sectionPos.z());
            if (plot != null && plot.getSubLevel() instanceof ServerSubLevel sl) {
                PhysicsOverloadGuard.onSubLevelBlockChanged(this.level, sl);
            }
            if (oldState == newState) {
                GuardDiagnostics.recordBlockChangeFastSkip();
                ci.cancel();
            }
            return;
        }

        if (oldState == newState) {
            GuardDiagnostics.recordBlockChangeFastSkip();
            ci.cancel();
            return;
        }

        if (this.ticketManager instanceof PhysicsChunkTicketManagerAccess ticketAccess
                && !ticketAccess.sableGuard$isSectionOrBoundaryNeighborTracked(sectionPos, localX, localY, localZ)) {
            if (this.arbitraryObjects != null && !this.arbitraryObjects.isEmpty()) {
                this.wakeUpObjectsAt(
                        (sectionPos.x() << 4) + localX,
                        (sectionPos.y() << 4) + localY,
                        (sectionPos.z() << 4) + localZ
                );
            }
            GuardDiagnostics.recordBlockChangeFastSkip();
            ci.cancel();
            return;
        }

        if (oldState != null && newState != null && oldState.getBlock() == newState.getBlock()) {
            final BlockPos worldPos = new BlockPos(
                    (sectionPos.x() << 4) + localX,
                    (sectionPos.y() << 4) + localY,
                    (sectionPos.z() << 4) + localZ
            );
            if (BlockChangePhysicsFilter.isSameBlockPhysicallyEquivalent(this.level, worldPos, oldState, newState)) {
                GuardDiagnostics.recordBlockChangeFastSkip();
                ci.cancel();
            }
        }
    }

    @Inject(method = "updateMassDataFromBlockChange", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$skipRemovedMassUpdate(
            final SubLevel subLevel,
            final BlockPos pos,
            final BlockState oldState,
            final BlockState newState,
            final boolean isRemoving,
            final CallbackInfo ci
    ) {
        if (subLevel == null || subLevel.isRemoved()) {
            ci.cancel();
        }
    }
}
