package dev.cerdavia.sableserverguard.mixin.lifecycle;

import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.PhysicsSubstepTracker;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents {@code Create: Aeroworks}'s {@code GyroscopeController#step} from permanently stalling
 * whenever Sable runs with {@code substepsPerTick == 1} (e.g. during {@code SUBSTEP_REDUCED}
 * watchdog protection or user-configured single substep) or after a single-substep cap skips the
 * final substep of a tick.
 *
 * <p>Upstream deduplicates multiple gyroscopes on the same sub-level using
 * {@code if (partial == this.lastTickedPartial) return;}, where {@code partial = (currentSubstep + 1) / substepsPerTick}.
 * At {@code substepsPerTick == 1}, {@code partial} is always {@code 1.0} on every tick, so after the
 * very first tick every subsequent tick returns early forever (leaving gyroscopes permanently
 * stuck at "Unstable / 0%" even after re-placing or re-assembling).
 *
 * <p>Resetting {@code lastTickedPartial} to {@code -1.0} whenever {@link PhysicsSubstepTracker#currentPhysicsTickSeq()}
 * advances preserves exact per-substep deduplication for multi-gyroscope ships while guaranteeing
 * execution across every physics tick.
 */
@Pseudo
@Mixin(
        targets = "com.mred231.aeroworks.content.gyroscope.GyroscopeController",
        priority = 1100,
        remap = false
)
public abstract class AeroworksGyroscopeGuardMixin {
    @Shadow(remap = false)
    private double lastTickedPartial;

    @Unique
    private long sableGuard$lastPhysicsTickSeq = Long.MIN_VALUE;

    @Inject(
            method = "step(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;DLdev/ryanhcode/sable/api/physics/handle/RigidBodyHandle;D)V",
            at = @At("HEAD"),
            remap = false
    )
    private void sableGuard$resetPartialGuardOnNewPhysicsTick(
            final ServerSubLevel subLevel,
            final double partial,
            final RigidBodyHandle rigidBody,
            final double dt,
            final CallbackInfo ci
    ) {
        final long currentSeq = PhysicsSubstepTracker.currentPhysicsTickSeq();
        if (currentSeq != this.sableGuard$lastPhysicsTickSeq) {
            this.sableGuard$lastPhysicsTickSeq = currentSeq;
            if (this.lastTickedPartial == partial) {
                GuardDiagnostics.recordGyroscopeStallPrevented();
            }
            this.lastTickedPartial = -1.0D;
        }
    }
}
