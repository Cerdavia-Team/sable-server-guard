package dev.cerdavia.sableserverguard.mixin.lifecycle;

import dev.cerdavia.sableserverguard.access.RapierPipelineBodyAccess;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.ryanhcode.sable.api.physics.object.rope.RopeHandle;
import dev.ryanhcode.sable.physics.impl.rapier.rope.RapierRopeHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards {@link RapierRopeHandle#setAttachment} against removed or unregistered
 * {@link ServerSubLevel} bodies so an invalid body ID is never passed into native
 * {@code Rapier3D.setRopeAttachment} (which would panic in {@code rapier/src/rope.rs}).
 */
@Mixin(value = RapierRopeHandle.class, priority = 1050, remap = false)
public abstract class RapierRopeHandleGuardMixin {
    @Inject(
            method = "setAttachment(Ldev/ryanhcode/sable/api/physics/object/rope/RopeHandle$AttachmentPoint;Lorg/joml/Vector3dc;Ldev/ryanhcode/sable/sublevel/ServerSubLevel;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$guardSetAttachment(
            final RopeHandle.AttachmentPoint point,
            final Vector3dc pos,
            final ServerSubLevel subLevel,
            final CallbackInfo ci
    ) {
        if (subLevel == null) {
            return;
        }
        boolean detached = subLevel.isRemoved();
        if (!detached) {
            final ServerLevel level = subLevel.getLevel();
            if (level != null) {
                final SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(level);
                if (system != null && system.getPipeline() instanceof RapierPipelineBodyAccess access) {
                    detached = !access.sableGuard$isBodyActive(subLevel);
                }
            }
        }
        if (detached) {
            GuardDiagnostics.recordRemovedBodyGuardTrip();
            GuardDiagnostics.warnLimited(
                    "rapier-rope-missing-body",
                    "Blocked RapierRopeHandle.setAttachment on missing/unregistered sub-level body {} (prevented native Rust panic)",
                    subLevel
            );
            ci.cancel();
        }
    }
}
