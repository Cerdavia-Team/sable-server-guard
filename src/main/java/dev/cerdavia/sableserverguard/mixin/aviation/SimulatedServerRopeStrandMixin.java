package dev.cerdavia.sableserverguard.mixin.aviation;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import org.spongepowered.asm.mixin.Pseudo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.UUID;

/**
 * Fixes two synchronous main-thread chunk-load freeze bugs in Simulated 1.3.0 {@code ServerRopeStrand}:
 * <ol>
 *   <li>{@code areAttachmentsLoaded(ServerLevel)} previously short-circuited {@code return getSubLevel(id) != null}
 *       on the very first sub-level attachment, completely skipping the other attachment (e.g. a ground/dock anchor
 *       in an unloaded chunk) and causing {@code RopeStrandHolderBehavior#destroyRopeIfAttachmentBroken()} to block
 *       the server thread for 3+ seconds synchronously loading that chunk from disk.</li>
 *   <li>For world attachments, {@code PhysicsChunkTicketManager#isChunkLoadedEnough} only checks ticket level
 *       ({@code DistanceManager#inBlockTickingRange}), which returns {@code true} before the chunk has finished
 *       loading to {@code ChunkStatus.FULL}; subsequent {@code ServerLevel#getBlockEntity} then stalls in
 *       {@code ServerChunkCache#managedBlock}.</li>
 * </ol>
 *
 * <p>Requiring {@code getChunkNow(cx, cz) != null} for every attachment (which Sable's {@code ServerChunkCacheMixin}
 * also resolves in O(1) for sub-level plot chunks) eliminates synchronous chunk loads while preserving 100%
 * rope integrity (ropes are never falsely destroyed merely because one endpoint's chunk is still loading).
 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.rope.strand.server.ServerRopeStrand", remap = false)
public abstract class SimulatedServerRopeStrandMixin {
    @Shadow
    private Map<Enum<?>, RopeAttachmentAccess> attachments;

    @Inject(method = "areAttachmentsLoaded", at = @At("HEAD"), cancellable = true, remap = false)
    private void sableGuard$requireAllAttachmentsChunkFull(
        ServerLevel level,
        CallbackInfoReturnable<Boolean> cir
    ) {
        if (level == null) {
            cir.setReturnValue(false);
            return;
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        for (RopeAttachmentAccess attachment : this.attachments.values()) {
            if (attachment == null) {
                continue;
            }
            UUID subLevelId = attachment.sableGuard$subLevelId();
            if (subLevelId != null) {
                if (container == null || container.getSubLevel(subLevelId) == null) {
                    cir.setReturnValue(false);
                    return;
                }
            }
            BlockPos pos = attachment.sableGuard$blockPos();
            if (pos != null) {
                int cx = pos.getX() >> 4;
                int cz = pos.getZ() >> 4;
                if (subLevelId == null && !PhysicsChunkTicketManager.isChunkLoadedEnough(level, cx, cz)) {
                    cir.setReturnValue(false);
                    return;
                }
                if (level.getChunkSource().getChunkNow(cx, cz) == null) {
                    AviationCounters.ROPE_READS_BLOCKED.record();
                    cir.setReturnValue(false);
                    return;
                }
            }
        }
        cir.setReturnValue(true);
    }

    @Inject(method = "isOwnerLoaded", at = @At("RETURN"), cancellable = true, remap = false)
    private void sableGuard$requireOwnerChunkFull(
        ServerLevel level,
        CallbackInfoReturnable<Boolean> cir
    ) {
        if (!Boolean.TRUE.equals(cir.getReturnValue()) || level == null) {
            return;
        }
        RopeAttachmentAccess start = null;
        for (var entry : attachments.entrySet()) {
            if ("START".equals(entry.getKey().name())) {
                start = entry.getValue();
                break;
            }
        }
        if (start != null && start.sableGuard$blockPos() != null) {
            BlockPos pos = start.sableGuard$blockPos();
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                AviationCounters.ROPE_READS_BLOCKED.record();
                cir.setReturnValue(false);
            }
        }
    }

    @WrapOperation(
        method = "applyAttachment",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
            remap = true
        ),
        remap = false
    )
    private BlockEntity sableGuard$nonLoadingApplyAttachmentGetBlockEntity(
        ServerLevel level,
        BlockPos pos,
        Operation<BlockEntity> original
    ) {
        if (pos != null) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) {
                AviationCounters.ROPE_READS_BLOCKED.record();
                return null;
            }
            return chunk.getBlockEntity(pos);
        }
        return original.call(level, pos);
    }
}
