package dev.cerdavia.sableserverguard.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.util.UUID;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.HoldingThrashGuard;
import dev.cerdavia.sableserverguard.lifecycle.SubLevelBoundsHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SubLevelHoldingChunkMap.class, priority = 1050, remap = false)
public abstract class SubLevelHoldingChunkMapGuardMixin {
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private ServerSubLevelContainer container;
    @Shadow @Final private Object2ObjectMap<UUID, HoldingSubLevel> allHoldingSubLevels;
    @Shadow @Final private Long2ObjectMap<SubLevelHoldingChunk> loadedHoldingChunks;

    // After crossing a chunk boundary a held body still carries its previous on-disk pointer.
    // Redirect only this snatch lookup. Sable owns dependency loading, dirty flags and serialization.
    @ModifyExpressionValue(
            method = "snatchAndLoad",
            at = @At(value = "INVOKE", target =
                    "Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;chunkPos()Lnet/minecraft/world/level/ChunkPos;"),
            require = 1
    )
    private ChunkPos sableGuard$useCurrentHolder(final ChunkPos savedChunk,
                                                final GlobalSavedSubLevelPointer pointer, final UUID id) {
        if (!ConfigManager.get().lifecycleEnabled() || id == null || !this.level.getServer().isSameThread()
                || this.container.getSubLevel(id) != null) {
            return savedChunk;
        }
        final HoldingSubLevel held = this.allHoldingSubLevels.get(id);
        if (held == null || !pointer.equals(held.pointer()) || !id.equals(held.data().uuid())) {
            return savedChunk;
        }
        // Only inspect memory on explicit retrieval. Never load a chunk to find a candidate.
        ChunkPos found = null;
        for (final SubLevelHoldingChunk chunk : this.loadedHoldingChunks.values()) {
            for (final HoldingSubLevel entry : chunk.getLoadedHoldingSubLevels()) {
                if (!id.equals(entry.data().uuid())) continue;
                if (entry != held || found != null || savedChunk.equals(chunk.getChunkPos())) return savedChunk;
                found = chunk.getChunkPos();
            }
        }
        return found == null ? savedChunk : found;
    }

    @Inject(
            method = "saveAll()V",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/sublevel/storage/holding/SubLevelHoldingChunkMap;processChanges()V",
                    shift = At.Shift.AFTER
            ),
            require = 1
    )
    private void sableGuard$drainRemovalsBeforeSerialization(final CallbackInfo ci) {
        this.container.processSubLevelRemovals();
    }

    @Inject(method = "moveToUnloaded", at = @At("HEAD"), cancellable = true, require = 1)
    private void sableGuard$trackRapidUnloadThrashing(
            final ServerSubLevel subLevel,
            final ChunkPos chunkPos,
            final CallbackInfo ci
    ) {
        if (subLevel != null && !subLevel.isRemoved()
                && ConfigManager.get().isZeroBoundsGuardActive()
                && SubLevelBoundsHelper.isZeroBounds(subLevel.boundingBox())
                && SubLevelBoundsHelper.syncBoundsIfValid(subLevel)) {
            GuardDiagnostics.recordZeroBoundsRepair();
            if (chunkPos != null && !SubLevelBoundsHelper.boundsOverlapExpandedChunk(subLevel.boundingBox(), chunkPos)) {
                GuardDiagnostics.recordBogusUnloadBlock();
                GuardDiagnostics.warnLimited(
                        "bogus-zero-unload:" + subLevel.getUniqueId(),
                        "Blocked bogus moveToUnloaded of SubLevel {} into chunk {} after repairing zero boundingBox to {}",
                        subLevel.getUniqueId(),
                        chunkPos,
                        subLevel.boundingBox()
                );
                ci.cancel();
                return;
            }
        }
        if (subLevel != null && this.level != null && ConfigManager.get().isHoldingThrashBackoffActive()) {
            HoldingThrashGuard.recordUnload(subLevel.getUniqueId(), this.level.getGameTime());
        }
    }

    @Inject(
            method = "loadHoldingSubLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/sublevel/ServerSubLevel;setLastSerializationPointer(Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;)V"
            ),
            require = 1
    )
    private void sableGuard$recordHoldingLoadSuccess(final HoldingSubLevel holding, final CallbackInfo ci) {
        if (holding != null && holding.data() != null && this.level != null) {
            HoldingThrashGuard.recordLoadSuccess(holding.data().uuid(), this.level.getGameTime());
        }
    }

    @Inject(
            method = "loadHoldingSubLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/slf4j/Logger;info(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"
            ),
            require = 1
    )
    private void sableGuard$recordHoldingLoadFailure(final HoldingSubLevel holding, final CallbackInfo ci) {
        if (holding != null && holding.data() != null && this.level != null && ConfigManager.get().isHoldingThrashBackoffActive()) {
            HoldingThrashGuard.recordLoadFailure(holding.data().uuid(), this.level.getGameTime());
        }
    }
}
