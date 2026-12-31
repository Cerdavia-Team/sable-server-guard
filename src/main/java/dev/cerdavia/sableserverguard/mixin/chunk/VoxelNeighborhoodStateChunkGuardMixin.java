package dev.cerdavia.sableserverguard.mixin.chunk;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cerdavia.sableserverguard.chunk.SableNonLoadingScope;
import dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState;
import dev.ryanhcode.sable.util.LevelAccelerator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Wraps cross-chunk {@link LevelAccelerator#getBlockState(BlockPos)} lookups inside
 * {@link VoxelNeighborhoodState#getState} with {@link SableNonLoadingScope} so evaluating
 * 6-face voxel neighbors on a chunk border never forces synchronous loading/generation of
 * an unready adjacent chunk.
 */
@Mixin(value = VoxelNeighborhoodState.class, priority = 1050, remap = false)
public abstract class VoxelNeighborhoodStateChunkGuardMixin {
    @WrapOperation(
            method = "getState(Ldev/ryanhcode/sable/util/LevelAccelerator;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/LevelChunk;)Ldev/ryanhcode/sable/physics/chunk/VoxelNeighborhoodState;",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/util/LevelAccelerator;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"
            ),
            require = 1
    )
    private static BlockState sableGuard$nonLoadingNeighborBlockState(
            final LevelAccelerator accelerator,
            final BlockPos pos,
            final Operation<BlockState> original
    ) {
        SableNonLoadingScope.enter();
        try {
            return original.call(accelerator, pos);
        } finally {
            SableNonLoadingScope.exit();
        }
    }
}
