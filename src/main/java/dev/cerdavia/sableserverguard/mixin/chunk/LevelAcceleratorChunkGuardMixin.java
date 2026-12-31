package dev.cerdavia.sableserverguard.mixin.chunk;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cerdavia.sableserverguard.chunk.SableNonLoadingScope;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.ryanhcode.sable.util.LevelAccelerator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents Sable's {@link LevelAccelerator#grabChunkFast} from falling back to synchronous
 * {@link Level#getChunk(int, int)} while inside {@link SableNonLoadingScope} (neighbor voxel
 * lookups during physics chunk upload and block-change updates), eliminating main-thread
 * {@code managedBlock} stalls and {@code Ticket[unknown 33]} leaks on chunk borders.
 *
 * <p>Also guards {@link LevelAccelerator#getBlockState(LevelChunk, BlockPos)} and
 * {@link LevelAccelerator#getFluidState(BlockPos)} against {@code null} chunks so missing
 * neighbor chunks cleanly report {@link Blocks#AIR} / {@link Fluids#EMPTY}.
 */
@Mixin(value = LevelAccelerator.class, priority = 1050, remap = false)
public abstract class LevelAcceleratorChunkGuardMixin {
    @WrapOperation(
            method = "grabChunkFast(IIJ)Lnet/minecraft/world/level/chunk/LevelChunk;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;"
            ),
            require = 1
    )
    private LevelChunk sableGuard$avoidSyncNeighborLoad(
            final Level level,
            final int chunkX,
            final int chunkZ,
            final Operation<LevelChunk> original
    ) {
        if (!level.isClientSide && SableNonLoadingScope.isActive()) {
            GuardDiagnostics.recordChunkReadGuardHit();
            return null;
        }
        return original.call(level, chunkX, chunkZ);
    }

    @Inject(
            method = "getBlockState(Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1
    )
    private void sableGuard$nullChunkBlockStateFallback(
            final LevelChunk chunk,
            final BlockPos pos,
            final CallbackInfoReturnable<BlockState> cir
    ) {
        if (chunk == null) {
            cir.setReturnValue(Blocks.AIR.defaultBlockState());
        }
    }

    @WrapOperation(
            method = "getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/chunk/LevelChunk;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"
            ),
            require = 1
    )
    private FluidState sableGuard$nullChunkFluidStateFallback(
            final LevelChunk chunk,
            final BlockPos pos,
            final Operation<FluidState> original
    ) {
        if (chunk == null) {
            return Fluids.EMPTY.defaultFluidState();
        }
        return original.call(chunk, pos);
    }
}
