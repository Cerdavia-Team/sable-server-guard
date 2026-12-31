package dev.cerdavia.sableserverguard.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.access.RapierPipelineBodyAccess;
import dev.cerdavia.sableserverguard.chunk.NonLoadingChunkAccess;
import dev.cerdavia.sableserverguard.chunk.SableNonLoadingScope;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard;
import dev.cerdavia.sableserverguard.lifecycle.RapierStepReentrancyGuard;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.api.sublevel.KinematicContraption;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.physics.impl.rapier.Rapier3D;
import dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.util.LevelAccelerator;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.ReferenceList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Guards every native JNI entry point on {@link RapierPhysicsPipeline} against unregistered or
 * already-removed {@link ServerSubLevel} bodies.
 *
 * <p>Sable's {@code assertBodyValid} only checks {@code body.isRemoved()} and does not verify
 * membership in {@code activeSubLevels}. Passing an unregistered sub-level ID into native
 * {@code sable_rapier} (including {@code addChunk}, {@code changeBlock}, {@code add*Constraint},
 * {@code createKinematicContraption}, and direct rigid-body operations) triggers an uncaught Rust
 * panic across FFI ({@code "No rigid body for id"}, {@code "No octree!"}, or
 * {@code "no entry found for key"}), aborting the JVM immediately without a Java crash report.
 */
@Mixin(value = RapierPhysicsPipeline.class, priority = 1050, remap = false)
public abstract class RapierPhysicsPipelineGuardMixin implements RapierPipelineBodyAccess {
    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Final
    private Int2ObjectMap<ServerSubLevel> activeSubLevels;

    @Shadow
    @Final
    private ReferenceList<PhysicsPipelineBody> queuedWakeUps;

    @Shadow
    public abstract Vector3d getLinearVelocity(PhysicsPipelineBody body, Vector3d dest);

    @Shadow
    public abstract Vector3d getAngularVelocity(PhysicsPipelineBody body, Vector3d dest);

    @Unique
    private final Vector3d sableGuard$quietLinVel = new Vector3d();

    @Unique
    private final Vector3d sableGuard$quietAngVel = new Vector3d();

    @Override
    public boolean sableGuard$isBodyActive(final ServerSubLevel subLevel) {
        return subLevel != null
                && !subLevel.isRemoved()
                && this.activeSubLevels.containsKey(Rapier3D.getID(subLevel));
    }

    @Override
    public void sableGuard$zeroVelocityWithoutWakeUp(final ServerSubLevel subLevel) {
        if (subLevel == null || this.level == null || this.sableGuard$isDetachedSubLevel(subLevel)) {
            return;
        }
        final long sceneHandle = Rapier3D.getSceneHandle(this.level);
        if (sceneHandle == 0L) {
            return;
        }
        this.getLinearVelocity(subLevel, this.sableGuard$quietLinVel.zero());
        this.getAngularVelocity(subLevel, this.sableGuard$quietAngVel.zero());
        if (this.sableGuard$quietLinVel.lengthSquared() > 1.0E-10D
                || this.sableGuard$quietAngVel.lengthSquared() > 1.0E-10D) {
            Rapier3D.addLinearAngularVelocities(
                    sceneHandle,
                    Rapier3D.getID(subLevel),
                    -this.sableGuard$quietLinVel.x,
                    -this.sableGuard$quietLinVel.y,
                    -this.sableGuard$quietLinVel.z,
                    -this.sableGuard$quietAngVel.x,
                    -this.sableGuard$quietAngVel.y,
                    -this.sableGuard$quietAngVel.z,
                    false
            );
        }
    }

    @Unique
    private boolean sableGuard$isDetachedSubLevel(final PhysicsPipelineBody body) {
        if (body instanceof ServerSubLevel sl) {
            return sl.isRemoved() || !this.activeSubLevels.containsKey(Rapier3D.getID(sl));
        }
        return false;
    }

    @Unique
    private boolean sableGuard$isPhysicsFrozenBody(final PhysicsPipelineBody body) {
        return body instanceof PhysicsFrozenSubLevelAccess pf && pf.sableGuard$isPhysicsFrozenNow();
    }

    @Unique
    private void sableGuard$noteGuardTrip(final Object target, final String op) {
        GuardDiagnostics.recordRemovedBodyGuardTrip();
        GuardDiagnostics.warnLimited(
                "rapier-missing-body:" + op,
                "Blocked RapierPhysicsPipeline.{} on missing/unregistered sub-level body {} (prevented native Rust panic)",
                op,
                target
        );
    }

    @Inject(method = "add(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Ldev/ryanhcode/sable/companion/math/Pose3dc;)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardDuplicateOrRemovedAdd(final ServerSubLevel subLevel, final Pose3dc pose, final CallbackInfo ci) {
        if (subLevel == null || subLevel.isRemoved() || this.activeSubLevels.containsKey(Rapier3D.getID(subLevel))) {
            ci.cancel();
        }
    }

    @Inject(
            method = "add(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Ldev/ryanhcode/sable/companion/math/Pose3dc;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/physics/impl/rapier/Rapier3D;createSubLevel(JI[D)V",
                    shift = At.Shift.AFTER
            ),
            require = 1
    )
    private void sableGuard$registerActiveSubLevelImmediately(final ServerSubLevel subLevel, final Pose3dc pose, final CallbackInfo ci) {
        // Register in activeSubLevels immediately after native createSubLevel so onStatsChanged()
        // inside add() sees the newly created body as active before Sable's trailing put() runs.
        this.activeSubLevels.put(Rapier3D.getID(subLevel), subLevel);
    }

    @Inject(method = "remove(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardMissingRemove(final ServerSubLevel subLevel, final CallbackInfo ci) {
        if (subLevel == null || !this.activeSubLevels.containsKey(Rapier3D.getID(subLevel))) {
            ci.cancel();
        }
    }

    @Inject(
            method = "add(Ldev/ryanhcode/sable/api/sublevel/KinematicContraption;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardAddContraption(final KinematicContraption contraption, final CallbackInfo ci) {
        if (contraption == null || this.level == null) {
            return;
        }
        final SubLevel containing = Sable.HELPER.getContaining(this.level, contraption.sable$getPosition());
        if (containing instanceof ServerSubLevel sl && this.sableGuard$isDetachedSubLevel(sl)) {
            this.sableGuard$noteGuardTrip(sl, "add(KinematicContraption)");
            ci.cancel();
        }
    }

    @Inject(
            method = "handleChunkSectionAddition(Lnet/minecraft/world/level/chunk/LevelChunkSection;IIIZ)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardChunkSectionAddition(
            final LevelChunkSection section,
            final int chunkX,
            final int sectionY,
            final int chunkZ,
            final boolean attachToSubLevel,
            final CallbackInfo ci
    ) {
        if (attachToSubLevel && this.level != null) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(this.level);
            if (container != null) {
                final LevelPlot plot = container.getPlot(chunkX, chunkZ);
                if (plot != null && plot.getSubLevel() instanceof ServerSubLevel sl && this.sableGuard$isDetachedSubLevel(sl)) {
                    this.sableGuard$noteGuardTrip(sl, "handleChunkSectionAddition");
                    ci.cancel();
                    return;
                }
            }
        }
        if (RapierStepReentrancyGuard.isInNativeStep()) {
            final RapierPhysicsPipeline self = (RapierPhysicsPipeline) (Object) this;
            RapierStepReentrancyGuard.defer(() -> {
                if (this.level == null) {
                    return;
                }
                final LevelChunk chunk = this.level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) {
                    return;
                }
                final int secIdx = this.level.getSectionIndexFromSectionY(sectionY);
                if (secIdx < 0 || secIdx >= chunk.getSectionsCount()) {
                    return;
                }
                self.handleChunkSectionAddition(chunk.getSection(secIdx), chunkX, sectionY, chunkZ, attachToSubLevel);
            });
            ci.cancel();
        }
    }

    @Inject(
            method = "handleChunkSectionRemoval(III)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$deferReentrantChunkSectionRemoval(
            final int chunkX,
            final int sectionY,
            final int chunkZ,
            final CallbackInfo ci
    ) {
        if (RapierStepReentrancyGuard.isInNativeStep()) {
            final RapierPhysicsPipeline self = (RapierPhysicsPipeline) (Object) this;
            RapierStepReentrancyGuard.defer(() -> self.handleChunkSectionRemoval(chunkX, sectionY, chunkZ));
            ci.cancel();
        }
    }

    @WrapOperation(
            method = "handleChunkSectionAddition(Lnet/minecraft/world/level/chunk/LevelChunkSection;IIIZ)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/util/LevelAccelerator;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"
            ),
            require = 1
    )
    private BlockState sableGuard$nonLoadingSectionAdditionBlockState(
            final LevelAccelerator accelerator,
            final BlockPos pos,
            final Operation<BlockState> original
    ) {
        if (!ConfigManager.get().chunkLeakGuardEnabled()) {
            return original.call(accelerator, pos);
        }
        SableNonLoadingScope.enter();
        try {
            return original.call(accelerator, pos);
        } finally {
            SableNonLoadingScope.exit();
        }
    }

    @Inject(
            method = "handleBlockChange(Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/chunk/LevelChunkSection;IIILnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardBlockChange(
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
        ServerSubLevel plotSubLevel = null;
        if (container != null && container.inBounds(sectionPos.x(), sectionPos.z())) {
            final LevelPlot plot = container.getPlot(sectionPos.x(), sectionPos.z());
            if (plot == null || !(plot.getSubLevel() instanceof ServerSubLevel sl) || this.sableGuard$isDetachedSubLevel(sl)) {
                this.sableGuard$noteGuardTrip(plot != null ? plot.getSubLevel() : sectionPos, "handleBlockChange");
                ci.cancel();
                return;
            }
            plotSubLevel = sl;
        }
        if (RapierStepReentrancyGuard.isInNativeStep()) {
            final RapierPhysicsPipeline self = (RapierPhysicsPipeline) (Object) this;
            final int cx = sectionPos.x();
            final int sy = sectionPos.y();
            final int cz = sectionPos.z();
            final ServerSubLevel deferredPlotSubLevel = plotSubLevel;
            RapierStepReentrancyGuard.defer(() -> {
                if (this.level == null) {
                    return;
                }
                final LevelChunk chunk = this.level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    return;
                }
                final int secIdx = this.level.getSectionIndexFromSectionY(sy);
                if (secIdx < 0 || secIdx >= chunk.getSectionsCount()) {
                    return;
                }
                self.handleBlockChange(sectionPos, chunk.getSection(secIdx), localX, localY, localZ, oldState, newState);
                if (deferredPlotSubLevel != null && !this.sableGuard$isDetachedSubLevel(deferredPlotSubLevel)) {
                    self.onStatsChanged(deferredPlotSubLevel);
                }
            });
            ci.cancel();
        }
    }

    @WrapOperation(
            method = "handleBlockChange(Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/chunk/LevelChunkSection;IIILnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"
            ),
            require = 1
    )
    private BlockState sableGuard$nonLoadingBlockChangeNeighborState(
            final ServerLevel serverLevel,
            final BlockPos neighborPos,
            final Operation<BlockState> original
    ) {
        if (!ConfigManager.get().chunkLeakGuardEnabled()) {
            return original.call(serverLevel, neighborPos);
        }
        if (serverLevel.isOutsideBuildHeight(neighborPos)) {
            return Blocks.VOID_AIR.defaultBlockState();
        }
        if (serverLevel.getChunkSource().getChunkNow(neighborPos.getX() >> 4, neighborPos.getZ() >> 4) == null) {
            GuardDiagnostics.recordChunkReadGuardHit();
            return Blocks.AIR.defaultBlockState();
        }
        return NonLoadingChunkAccess.getBlockStateIfLoaded(serverLevel, neighborPos, Blocks.AIR.defaultBlockState());
    }

    @Inject(
            method = "addConstraint(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Ldev/ryanhcode/sable/api/physics/constraint/PhysicsConstraintConfiguration;)Ldev/ryanhcode/sable/api/physics/constraint/PhysicsConstraintHandle;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private <T extends PhysicsConstraintHandle> void sableGuard$guardAddConstraint(
            final PhysicsPipelineBody bodyA,
            final PhysicsPipelineBody bodyB,
            final PhysicsConstraintConfiguration<T> config,
            final CallbackInfoReturnable<T> cir
    ) {
        if ((bodyA != null && this.sableGuard$isDetachedSubLevel(bodyA))
                || (bodyB != null && this.sableGuard$isDetachedSubLevel(bodyB))) {
            this.sableGuard$noteGuardTrip(bodyA != null ? bodyA : bodyB, "addConstraint");
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "physicsTick(D)V", at = @At("HEAD"), require = 1)
    private void sableGuard$pruneDetachedQueuedWakeUps(final double dt, final CallbackInfo ci) {
        if (this.queuedWakeUps != null && !this.queuedWakeUps.isEmpty()) {
            this.queuedWakeUps.removeIf(body -> this.sableGuard$isDetachedSubLevel(body) || this.sableGuard$isPhysicsFrozenBody(body));
        }
    }

    @WrapOperation(
            method = "physicsTick(D)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/physics/impl/rapier/Rapier3D;step(JD)V"
            ),
            require = 1
    )
    private void sableGuard$guardNativeStepReentrancy(
            final long sceneHandle,
            final double dt,
            final Operation<Void> original
    ) {
        RapierStepReentrancyGuard.enterNativeStep();
        try {
            original.call(sceneHandle, dt);
        } finally {
            RapierStepReentrancyGuard.exitNativeStepAndFlush();
        }
    }

    @WrapOperation(
            method = "processCollisionEffects()V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/physics/impl/rapier/Rapier3D;clearCollisions(J)[D"
            ),
            require = 1
    )
    private double[] sableGuard$observeCollisionTelemetry(final long sceneHandle, final Operation<double[]> original) {
        final double[] collisions = original.call(sceneHandle);
        PhysicsOverloadGuard.recordCollisionBatch(this.level, this.activeSubLevels, collisions);
        return collisions;
    }

    @Inject(method = "readPose(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Ldev/ryanhcode/sable/companion/math/Pose3d;)Ldev/ryanhcode/sable/companion/math/Pose3d;", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardReadPose(final ServerSubLevel subLevel, final Pose3d dest, final CallbackInfoReturnable<Pose3d> cir) {
        if (subLevel == null || this.sableGuard$isDetachedSubLevel(subLevel)) {
            this.sableGuard$noteGuardTrip(subLevel, "readPose");
            final Pose3d out = dest != null ? dest : new Pose3d();
            if (subLevel != null && subLevel.logicalPose() != null) {
                out.set(subLevel.logicalPose());
            }
            cir.setReturnValue(out);
        }
    }

    @Inject(method = "onStatsChanged(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardOnStatsChanged(final ServerSubLevel subLevel, final CallbackInfo ci) {
        if (subLevel == null || this.sableGuard$isDetachedSubLevel(subLevel)) {
            this.sableGuard$noteGuardTrip(subLevel, "onStatsChanged");
            ci.cancel();
            return;
        }
        if (RapierStepReentrancyGuard.isInNativeStep()) {
            final RapierPhysicsPipeline self = (RapierPhysicsPipeline) (Object) this;
            RapierStepReentrancyGuard.defer(() -> self.onStatsChanged(subLevel));
            ci.cancel();
        }
    }

    @Inject(method = "teleport(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Lorg/joml/Vector3dc;Lorg/joml/Quaterniondc;)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardTeleport(final PhysicsPipelineBody body, final Vector3dc pos, final Quaterniondc rot, final CallbackInfo ci) {
        if (this.sableGuard$isDetachedSubLevel(body)) {
            this.sableGuard$noteGuardTrip(body, "teleport");
            ci.cancel();
        }
    }

    @Inject(method = "applyImpulse(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardApplyImpulse(final PhysicsPipelineBody body, final Vector3dc point, final Vector3dc impulse, final CallbackInfo ci) {
        if (this.sableGuard$isDetachedSubLevel(body)) {
            this.sableGuard$noteGuardTrip(body, "applyImpulse");
            ci.cancel();
        } else if (this.sableGuard$isPhysicsFrozenBody(body)) {
            ci.cancel();
        }
    }

    @Inject(method = "applyLinearAndAngularImpulse(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;Z)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardApplyLinearAndAngularImpulse(final PhysicsPipelineBody body, final Vector3dc linear, final Vector3dc angular, final boolean wakeUp, final CallbackInfo ci) {
        if (this.sableGuard$isDetachedSubLevel(body)) {
            this.sableGuard$noteGuardTrip(body, "applyLinearAndAngularImpulse");
            ci.cancel();
        } else if (this.sableGuard$isPhysicsFrozenBody(body)) {
            ci.cancel();
        }
    }

    @Inject(method = "addLinearAndAngularVelocity(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardAddLinearAndAngularVelocity(final PhysicsPipelineBody body, final Vector3dc linear, final Vector3dc angular, final CallbackInfo ci) {
        if (this.sableGuard$isDetachedSubLevel(body)) {
            this.sableGuard$noteGuardTrip(body, "addLinearAndAngularVelocity");
            ci.cancel();
        } else if (this.sableGuard$isPhysicsFrozenBody(body)) {
            ci.cancel();
        }
    }

    @Inject(method = "getLinearVelocity(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Lorg/joml/Vector3d;)Lorg/joml/Vector3d;", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardGetLinearVelocity(final PhysicsPipelineBody body, final Vector3d dest, final CallbackInfoReturnable<Vector3d> cir) {
        if (this.sableGuard$isDetachedSubLevel(body)) {
            this.sableGuard$noteGuardTrip(body, "getLinearVelocity");
            cir.setReturnValue(dest != null ? dest.zero() : new Vector3d());
        }
    }

    @Inject(method = "getAngularVelocity(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Lorg/joml/Vector3d;)Lorg/joml/Vector3d;", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardGetAngularVelocity(final PhysicsPipelineBody body, final Vector3d dest, final CallbackInfoReturnable<Vector3d> cir) {
        if (this.sableGuard$isDetachedSubLevel(body)) {
            this.sableGuard$noteGuardTrip(body, "getAngularVelocity");
            cir.setReturnValue(dest != null ? dest.zero() : new Vector3d());
        }
    }

    @Inject(method = "wakeUp(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$guardWakeUp(final PhysicsPipelineBody body, final CallbackInfo ci) {
        if (this.sableGuard$isDetachedSubLevel(body)) {
            this.sableGuard$noteGuardTrip(body, "wakeUp");
            ci.cancel();
        } else if (this.sableGuard$isPhysicsFrozenBody(body)) {
            ci.cancel();
        }
    }
}
