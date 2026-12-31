package dev.cerdavia.sableserverguard.mixin.lifecycle;

import dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.access.VoidFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.config.SableGuardConfig;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.BoundsSyncGuard;
import dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerSubLevel.class, priority = 1050, remap = false)
public abstract class ServerSubLevelGuardMixin implements VoidFrozenSubLevelAccess, PhysicsFrozenSubLevelAccess {
    @Unique
    private boolean sableGuard$voidFrozen;

    @Unique
    private boolean sableGuard$manualPhysicsFrozen;

    @Unique
    private long sableGuard$autoPhysicsFrozenUntil = Long.MIN_VALUE;

    @Unique
    private boolean sableGuard$unmannedPoweredAutoFrozen;

    @Unique
    private boolean sableGuard$aboveCeiling;

    @Unique
    private long sableGuard$lastCeilingNotifyTick = Long.MIN_VALUE;

    @Unique
    private final Vector3d sableGuard$linVel = new Vector3d();

    @Unique
    private final Vector3d sableGuard$deltaLin = new Vector3d();

    @Unique
    private final Vector3d sableGuard$zeroAng = new Vector3d();

    @Override
    public boolean sableGuard$isVoidFrozen() {
        return this.sableGuard$voidFrozen;
    }

    @Override
    public void sableGuard$setVoidFrozen(final boolean frozen) {
        this.sableGuard$voidFrozen = frozen;
    }

    @Override
    public boolean sableGuard$isPhysicsFrozen(final long gameTime) {
        return this.sableGuard$manualPhysicsFrozen || gameTime < this.sableGuard$autoPhysicsFrozenUntil;
    }

    @Override
    public boolean sableGuard$isPhysicsFrozenNow() {
        if (this.sableGuard$manualPhysicsFrozen) {
            return true;
        }
        if (this.sableGuard$autoPhysicsFrozenUntil == Long.MIN_VALUE) {
            return false;
        }
        final ServerLevel level = ((ServerSubLevel) (Object) this).getLevel();
        return level != null && level.getGameTime() < this.sableGuard$autoPhysicsFrozenUntil;
    }

    @Override
    public boolean sableGuard$isManuallyPhysicsFrozen() {
        return this.sableGuard$manualPhysicsFrozen;
    }

    @Override
    public long sableGuard$getAutoPhysicsFrozenUntil() {
        return this.sableGuard$autoPhysicsFrozenUntil;
    }

    @Override
    public void sableGuard$setAutoPhysicsFrozenUntil(final long untilTick) {
        this.sableGuard$autoPhysicsFrozenUntil = untilTick;
        if (untilTick == Long.MIN_VALUE) {
            this.sableGuard$unmannedPoweredAutoFrozen = false;
        }
    }

    @Override
    public void sableGuard$setManualPhysicsFrozen(final boolean frozen) {
        this.sableGuard$manualPhysicsFrozen = frozen;
        if (frozen) {
            this.sableGuard$unmannedPoweredAutoFrozen = false;
        }
    }

    @Override
    public boolean sableGuard$isUnmannedPoweredAutoFrozen() {
        return this.sableGuard$unmannedPoweredAutoFrozen;
    }

    @Override
    public void sableGuard$setUnmannedPoweredAutoFrozen(final boolean unmannedPoweredAutoFrozen) {
        this.sableGuard$unmannedPoweredAutoFrozen = unmannedPoweredAutoFrozen;
    }

    @Override
    public void sableGuard$clearPhysicsFreeze() {
        this.sableGuard$manualPhysicsFrozen = false;
        this.sableGuard$autoPhysicsFrozenUntil = Long.MIN_VALUE;
        this.sableGuard$unmannedPoweredAutoFrozen = false;
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$skipRemovedTick(final CallbackInfo ci) {
        if (((ServerSubLevel) (Object) this).isRemoved()) {
            ci.cancel();
        }
    }

    @Inject(method = "applyQueuedForces", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$skipVoidFrozenQueuedForces(
            final SubLevelPhysicsSystem system,
            final RigidBodyHandle handle,
            final double dt,
            final CallbackInfo ci
    ) {
        if (this.sableGuard$voidFrozen || this.sableGuard$isPhysicsFrozenNow() || ((ServerSubLevel) (Object) this).isRemoved()) {
            ci.cancel();
        }
    }

    @Inject(method = "applyQueuedForces", at = @At("TAIL"), require = 1)
    private void sableGuard$applySoftAltitudeCeiling(
            final SubLevelPhysicsSystem system,
            final RigidBodyHandle handle,
            final double dt,
            final CallbackInfo ci
    ) {
        final ServerSubLevel self = (ServerSubLevel) (Object) this;
        if (this.sableGuard$voidFrozen || self.isRemoved() || system == null) {
            return;
        }
        final SableGuardConfig cfg = ConfigManager.get();
        if (!cfg.isSoftAltitudeCeilingActive()) {
            this.sableGuard$aboveCeiling = false;
            return;
        }
        final BoundingBox3dc bbox = self.boundingBox();
        if (bbox == null) {
            return;
        }
        final double ceilingY = cfg.softAltitudeCeilingY();
        if (bbox.maxY() <= ceilingY) {
            this.sableGuard$aboveCeiling = false;
            return;
        }

        final PhysicsPipeline pipeline = system.getPipeline();
        if (pipeline == null) {
            return;
        }
        final double currentVy;
        try {
            pipeline.getLinearVelocity(self, this.sableGuard$linVel.zero());
            currentVy = this.sableGuard$linVel.y;
        } catch (final RuntimeException ignored) {
            return;
        }

        final double deltaVy = BoundsSyncGuard.computeSoftAltitudeCeilingDeltaVy(bbox.maxY(), ceilingY, currentVy);
        if (deltaVy < -1.0E-4D) {
            this.sableGuard$deltaLin.set(0.0D, deltaVy, 0.0D);
            try {
                pipeline.addLinearAndAngularVelocity(self, this.sableGuard$deltaLin, this.sableGuard$zeroAng);
            } catch (final RuntimeException ignored) {
                return;
            }
        }

        final ServerLevel level = self.getLevel();
        final long gameTime = level != null ? level.getGameTime() : 0L;
        final boolean entered = !this.sableGuard$aboveCeiling;
        this.sableGuard$aboveCeiling = true;
        if (entered) {
            GuardDiagnostics.recordAltitudeCeilingClamp();
            GuardDiagnostics.warnLimited(
                    "altitude-ceiling:" + self.getUniqueId(),
                    "Soft-clamped high-altitude sub-level {} above Y={} (maxY={}, vy={})",
                    self.getUniqueId(),
                    ceilingY,
                    bbox.maxY(),
                    currentVy
            );
        }
        if (level != null && (entered || gameTime - this.sableGuard$lastCeilingNotifyTick >= 100L)) {
            this.sableGuard$lastCeilingNotifyTick = gameTime;
            final double pad = 4.0D;
            final List<ServerPlayer> aboard = level.getPlayers(player -> {
                final Vec3 c = player.getBoundingBox().getCenter();
                return c.x >= bbox.minX() - pad && c.x <= bbox.maxX() + pad
                        && c.y >= bbox.minY() - pad && c.y <= bbox.maxY() + pad
                        && c.z >= bbox.minZ() - pad && c.z <= bbox.maxZ() + pad;
            });
            if (!aboard.isEmpty()) {
                final Component msg = Component.literal(
                        "§e已到达高空软限高 (Y=" + (int) Math.round(ceilingY) + ")，飞艇向上爬升已自动缓冲"
                );
                for (int i = 0; i < aboard.size(); i++) {
                    aboard.get(i).displayClientMessage(msg, true);
                }
            }
        }
    }

    @Inject(method = "prePhysicsTick", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$freezeVoidFallenSubLevelPhysics(
            final SubLevelPhysicsSystem system,
            final RigidBodyHandle handle,
            final double dt,
            final CallbackInfo ci
    ) {
        final ServerSubLevel self = (ServerSubLevel) (Object) this;
        if (self.isRemoved()) {
            ci.cancel();
            return;
        }
        if (this.sableGuard$isPhysicsFrozenNow()) {
            if (system != null) {
                PhysicsOverloadGuard.zeroVelocityQuietly(system.getPipeline(), self);
            }
            ci.cancel();
            return;
        }
        final SableGuardConfig cfg = ConfigManager.get();
        if (!cfg.isVoidSubLevelFreezeActive()) {
            this.sableGuard$voidFrozen = false;
            return;
        }
        final ServerLevel level = self.getLevel();
        final BoundingBox3dc bbox = self.boundingBox();
        if (level == null || bbox == null) {
            return;
        }
        final double freezeThresholdY = level.getMinBuildHeight() - cfg.voidFreezeDepthBelowMinY();
        if (bbox.maxY() < freezeThresholdY) {
            // Non-destructive soft freeze: NEVER call pipeline.remove(self) on a live ServerSubLevel.
            // Native sable_rapier's removeSubLevel deletes octrees/bodies/ImpulseJoints without
            // cleaning Sable's Rust scene.joints/scene.ropes tables, causing SIGABRT on the same
            // substep or on subsequent plot chunk uploads / block changes / constraint calls.
            if (system != null) {
                final PhysicsPipeline pipeline = system.getPipeline();
                if (pipeline != null) {
                    try {
                        pipeline.resetVelocity(self);
                    } catch (final Throwable ignored) {
                        // Body may already be inactive; keep soft-frozen safely.
                    }
                }
            }
            if (!this.sableGuard$voidFrozen) {
                this.sableGuard$voidFrozen = true;
                GuardDiagnostics.recordVoidSubLevelFreeze();
                GuardDiagnostics.warnLimited(
                        "void-sublevel:" + self.getUniqueId(),
                        "Soft-froze void-fallen sub-level {} below y={} (maxY={}) — velocity zeroed & actors paused while keeping Rapier body valid",
                        self.getUniqueId(),
                        freezeThresholdY,
                        bbox.maxY()
                );
            }
            ci.cancel();
        } else if (this.sableGuard$voidFrozen) {
            this.sableGuard$voidFrozen = false;
        }
    }
}
