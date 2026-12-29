package dev.cerdavia.sableserverguard.mixin.lifecycle;

import dev.cerdavia.sableserverguard.access.VoidFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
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
 * Guards every pipeline-calling method on {@link RigidBodyHandle} against removed physics bodies.
 */
@Mixin(value = RigidBodyHandle.class, priority = 1100, remap = false)
public abstract class RigidBodyHandleGuardMixin {
    @Shadow @Final private PhysicsPipelineBody body;

    @Shadow public abstract boolean isValid();

    @Unique
    private boolean sableGuard$isBlockedBody(final String op) {
        if (this.body != null && this.isValid()) {
            return false;
        }
        GuardDiagnostics.recordRemovedBodyGuardTrip();
        GuardDiagnostics.warnLimited(
                "removed-rigid-body-" + op,
                "Blocked RigidBodyHandle.{} on already-removed physics body {}",
                op,
                this.body
        );
        return true;
    }

    @Inject(
            method = "getLinearVelocity()Lorg/joml/Vector3dc;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardGetLinearVelocity(final CallbackInfoReturnable<Vector3dc> cir) {
        if (this.sableGuard$isBlockedBody("getLinearVelocity")) {
            cir.setReturnValue(new Vector3d());
        }
    }

    @Inject(
            method = "getLinearVelocity(Lorg/joml/Vector3d;)Lorg/joml/Vector3d;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardGetLinearVelocityDest(final Vector3d dest, final CallbackInfoReturnable<Vector3d> cir) {
        if (this.sableGuard$isBlockedBody("getLinearVelocity(dest)")) {
            cir.setReturnValue(dest != null ? dest.zero() : new Vector3d());
        }
    }

    @Inject(
            method = "getAngularVelocity()Lorg/joml/Vector3dc;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardGetAngularVelocity(final CallbackInfoReturnable<Vector3dc> cir) {
        if (this.sableGuard$isBlockedBody("getAngularVelocity")) {
            cir.setReturnValue(new Vector3d());
        }
    }

    @Inject(
            method = "getAngularVelocity(Lorg/joml/Vector3d;)Lorg/joml/Vector3d;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardGetAngularVelocityDest(final Vector3d dest, final CallbackInfoReturnable<Vector3d> cir) {
        if (this.sableGuard$isBlockedBody("getAngularVelocity(dest)")) {
            cir.setReturnValue(dest != null ? dest.zero() : new Vector3d());
        }
    }

    @Inject(
            method = "applyImpulseAtPoint(Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardApplyImpulseJoml(final Vector3dc pos, final Vector3dc impulse, final CallbackInfo ci) {
        if (this.sableGuard$isBlockedBody("applyImpulseAtPoint")) {
            ci.cancel();
        }
    }

    @Inject(
            method = "applyImpulseAtPoint(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardApplyImpulseVec3(final Vec3 pos, final Vec3 impulse, final CallbackInfo ci) {
        if (this.sableGuard$isBlockedBody("applyImpulseAtPoint(Vec3)")) {
            ci.cancel();
        }
    }

    @Inject(
            method = "applyLinearAndAngularImpulse(Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;Z)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardApplyLinearAndAngularImpulse(
            final Vector3dc linear,
            final Vector3dc angular,
            final boolean wakeUp,
            final CallbackInfo ci
    ) {
        if (this.sableGuard$isBlockedBody("applyLinearAndAngularImpulse")) {
            ci.cancel();
        }
    }

    @Inject(
            method = "addLinearAndAngularVelocity(Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardAddLinearAndAngularVelocity(
            final Vector3dc linear,
            final Vector3dc angular,
            final CallbackInfo ci
    ) {
        if (this.sableGuard$isBlockedBody("addLinearAndAngularVelocity")) {
            ci.cancel();
        }
    }

    @Inject(
            method = "teleport(Lorg/joml/Vector3dc;Lorg/joml/Quaterniondc;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardTeleport(final Vector3dc pos, final Quaterniondc rot, final CallbackInfo ci) {
        if (this.sableGuard$isBlockedBody("teleport")) {
            ci.cancel();
            return;
        }
        if (this.body instanceof ServerSubLevel sl && sl instanceof VoidFrozenSubLevelAccess vf && vf.sableGuard$isVoidFrozen()) {
            if (pos != null) {
                final ServerLevel level = sl.getLevel();
                final double freezeThresholdY = level != null
                        ? level.getMinBuildHeight() - ConfigManager.get().voidFreezeDepthBelowMinY()
                        : Double.NEGATIVE_INFINITY;
                if (pos.y() >= freezeThresholdY) {
                    vf.sableGuard$setVoidFrozen(false);
                }
            }
        }
    }
}
