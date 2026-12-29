package dev.cerdavia.sableserverguard.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Collection;
import java.util.Iterator;

/**
 * Prunes already-removed {@code LaunchedPlungerEntity} entries from Simulated's static
 * {@code LaunchedPlungerServerHandler.LEVEL_PLUNGERS} collection before {@code physicsTickAllPlungers}
 * iterates them, stopping infinite zombie physics-tick loops and thousands of repeated log warnings.
 */
@Pseudo
@Mixin(
        targets = "dev.simulated_team.simulated.content.entities.launched_plunger.LaunchedPlungerServerHandler",
        priority = 1100,
        remap = false
)
public abstract class LaunchedPlungerServerHandlerGuardMixin {
    @WrapOperation(
            method = "physicsTickAllPlungers(Ldev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem;D)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Collection;iterator()Ljava/util/Iterator;"
            ),
            require = 1,
            remap = false
    )
    private static Iterator<?> sableGuard$pruneRemovedPlungersBeforeTick(
            final Collection<?> plungers,
            final Operation<Iterator<?>> original
    ) {
        if (plungers != null && !plungers.isEmpty()) {
            final Iterator<?> pruneIt = plungers.iterator();
            int pruned = 0;
            while (pruneIt.hasNext()) {
                final Object entry = pruneIt.next();
                if (entry == null || (entry instanceof Entity entity && entity.isRemoved())) {
                    pruneIt.remove();
                    pruned++;
                }
            }
            if (pruned > 0) {
                GuardDiagnostics.recordZombiePlungersPruned(pruned);
                GuardDiagnostics.warnLimited(
                        "zombie-plunger-prune",
                        "Pruned {} removed LaunchedPlungerEntity entries from LaunchedPlungerServerHandler.LEVEL_PLUNGERS",
                        pruned
                );
            }
        }
        return original.call(plungers);
    }
}
