package dev.cerdavia.sableserverguard.mixin.lifecycle;

import dev.cerdavia.sableserverguard.access.PhysicsChunkTicketManagerAccess;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.SubLevelBoundsHelper;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicket;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import java.util.List;
import java.util.Map;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Second-line defense before {@link PhysicsChunkTicketManager#update}: ensures no live
 * {@link ServerSubLevel} with valid plot blocks enters chunk-residency checks with uninitialized
 * zero global bounds {@code (0,0,0..0,0,0)}, which would otherwise mis-unload it into chunk {@code [-1, -1]}.
 *
 * <p>Also exposes O(1) section tracking lookups via {@link PhysicsChunkTicketManagerAccess} for
 * {@code SubLevelPhysicsSystem#handleBlockChange} fast-skipping.
 */
@Mixin(value = PhysicsChunkTicketManager.class, priority = 1050, remap = false)
public abstract class PhysicsChunkTicketManagerGuardMixin implements PhysicsChunkTicketManagerAccess {
    @Shadow
    @Final
    private Map<SectionPos, PhysicsChunkTicket> physicsChunks;

    @Override
    public boolean sableGuard$hasTrackedPhysicsChunks() {
        return this.physicsChunks != null && !this.physicsChunks.isEmpty();
    }

    @Override
    public boolean sableGuard$isSectionTracked(final SectionPos sectionPos) {
        return sectionPos != null && this.physicsChunks != null && this.physicsChunks.containsKey(sectionPos);
    }

    @Override
    public boolean sableGuard$isSectionOrBoundaryNeighborTracked(
            final SectionPos sectionPos,
            final int localX,
            final int localY,
            final int localZ
    ) {
        if (sectionPos == null || this.physicsChunks == null || this.physicsChunks.isEmpty()) {
            return false;
        }
        if (this.physicsChunks.containsKey(sectionPos)) {
            return true;
        }
        final int sx = sectionPos.x();
        final int sy = sectionPos.y();
        final int sz = sectionPos.z();
        if (localX == 0 && this.physicsChunks.containsKey(SectionPos.of(sx - 1, sy, sz))) {
            return true;
        }
        if (localX == 15 && this.physicsChunks.containsKey(SectionPos.of(sx + 1, sy, sz))) {
            return true;
        }
        if (localY == 0 && this.physicsChunks.containsKey(SectionPos.of(sx, sy - 1, sz))) {
            return true;
        }
        if (localY == 15 && this.physicsChunks.containsKey(SectionPos.of(sx, sy + 1, sz))) {
            return true;
        }
        if (localZ == 0 && this.physicsChunks.containsKey(SectionPos.of(sx, sy, sz - 1))) {
            return true;
        }
        return localZ == 15 && this.physicsChunks.containsKey(SectionPos.of(sx, sy, sz + 1));
    }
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
