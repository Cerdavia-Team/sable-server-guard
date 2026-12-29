package dev.cerdavia.sableserverguard.mixin.lifecycle;

import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.SubLevelBoundsHelper;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Second-line defense before {@link PhysicsChunkTicketManager#update}: ensures no live
 * {@link ServerSubLevel} with valid plot blocks enters chunk-residency checks with uninitialized
 * zero global bounds {@code (0,0,0..0,0,0)}, which would otherwise mis-unload it into chunk {@code [-1, -1]}.
 */
@Mixin(value = PhysicsChunkTicketManager.class, priority = 1050, remap = false)
public abstract class PhysicsChunkTicketManagerGuardMixin {
    @Inject(method = "update", at = @At("HEAD"), require = 1)
    private void sableGuard$repairZeroBoundsBeforeTicketUpdate(
            final ServerLevel level,
            final ServerSubLevelContainer container,
            final SubLevelPhysicsSystem physicsSystem,
            final PhysicsPipeline pipeline,
            final double dt,
            final CallbackInfo ci
    ) {
        if (container == null || !ConfigManager.get().isZeroBoundsGuardActive()) {
            return;
        }
        final List<ServerSubLevel> subLevels = container.getAllSubLevels();
        for (int i = 0; i < subLevels.size(); i++) {
            final ServerSubLevel sub = subLevels.get(i);
            if (sub != null && !sub.isRemoved()
                    && SubLevelBoundsHelper.isZeroBounds(sub.boundingBox())
                    && SubLevelBoundsHelper.syncBoundsIfValid(sub)) {
                GuardDiagnostics.recordZeroBoundsRepair();
                GuardDiagnostics.warnLimited(
                        "zero-bounds-ticket:" + sub.getUniqueId(),
                        "Repaired uninitialized zero boundingBox for SubLevel {} before PhysicsChunkTicketManager.update (repaired={})",
                        sub.getUniqueId(),
                        sub.boundingBox()
                );
            }
        }
    }
}
