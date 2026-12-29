package dev.cerdavia.sableserverguard.mixin.lifecycle;

import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.SubLevelBoundsHelper;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fixes upstream Sable 2.0.x bug where {@link SubLevelAssemblyHelper#assembleBlocks} returns a newly
 * created (or heat-map split) {@link ServerSubLevel} without calling {@code updateBoundingBox()}.
 *
 * <p>When triggered during {@code SubLevelHeatMapManager.split()} inside {@code SubLevelContainer.tick()},
 * the new split sub-levels do not get ticked before {@code PhysicsChunkTicketManager.update()} runs in the
 * same tick, leaving them with zeroed global bounds {@code (0,0,0..0,0,0)} and causing Sable to immediately
 * unload them into world-origin holding chunk {@code [-1, -1]}.
 */
@Mixin(value = SubLevelAssemblyHelper.class, priority = 1050, remap = false)
public abstract class SubLevelAssemblyHelperGuardMixin {
    @Inject(method = "assembleBlocks", at = @At("RETURN"), require = 1)
    private static void sableGuard$syncAssembledBounds(
            final ServerLevel level,
            final BlockPos origin,
            final Iterable<BlockPos> blocks,
            final BoundingBox3ic box,
            final CallbackInfoReturnable<ServerSubLevel> cir
    ) {
        final ServerSubLevel created = cir.getReturnValue();
        if (created == null || created.isRemoved() || !ConfigManager.get().isZeroBoundsGuardActive()) {
            return;
        }
        if (SubLevelBoundsHelper.isZeroBounds(created.boundingBox())
                && SubLevelBoundsHelper.syncBoundsIfValid(created)) {
            GuardDiagnostics.recordAssembledBoundsSync();
        }
    }
}
