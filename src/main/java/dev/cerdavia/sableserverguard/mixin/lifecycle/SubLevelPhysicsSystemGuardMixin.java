package dev.cerdavia.sableserverguard.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.access.VoidFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.physics.config.PhysicsConfigData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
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
    private int currentSubstep;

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
