package dev.cerdavia.sableserverguard.mixin.aviation;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import org.spongepowered.asm.mixin.Pseudo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Prevents Simulated {@code RopeStrandHolderBehavior#destroyRope} and {@code RopeStrandHolderBehavior#destroy}
 * from triggering synchronous disk chunk loads via {@code Level#getBlockEntity(BlockPos)} when detaching a
 * rope whose far endpoint resides in an unloaded or still-loading chunk.
 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.rope.RopeStrandHolderBehavior", remap = false)
public abstract class SimulatedRopeStrandHolderGuardMixin {

    @WrapOperation(
        method = {
            "destroyRope",
            "destroy"
        },
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
            remap = true
        ),
        remap = false
    )
    private BlockEntity sableGuard$nonLoadingRopeDestroyGetBlockEntity(
        Level level,
        BlockPos pos,
        Operation<BlockEntity> original
    ) {
        if (level instanceof ServerLevel serverLevel && pos != null) {
            LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) {
                AviationCounters.ROPE_READS_BLOCKED.record();
                return null;
            }
            return chunk.getBlockEntity(pos);
        }
        return original.call(level, pos);
    }
}
